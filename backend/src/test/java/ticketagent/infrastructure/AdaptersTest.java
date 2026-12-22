package ticketagent.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.langfuse.client.LangfuseClient;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestClient;
import ticketagent.application.Prompts;
import ticketagent.application.RunContext;
import ticketagent.application.port.DecisionModel;
import ticketagent.application.port.DecisionModel.Question;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.LanguageModel.Request;
import ticketagent.application.port.LanguageModel.Tool;
import ticketagent.application.port.LanguageModel.UnreadableAnswerException;
import ticketagent.application.port.Observation;
import ticketagent.application.port.PromptText;
import ticketagent.domain.Action;
import ticketagent.domain.Decision;
import ticketagent.domain.Event;
import ticketagent.domain.Models;
import ticketagent.domain.Ticket;
import ticketagent.infrastructure.ai.GeminiDecisionModel;
import ticketagent.infrastructure.ai.SpringAiLanguageModel;
import ticketagent.infrastructure.langfuse.LangfusePrompts;
import ticketagent.infrastructure.langfuse.LangfuseTracing;

/** What really goes over the network and how answers are read. */
class AdaptersTest {
    private static final Request REQUEST = new Request("m", new PromptText("decide", "system", 3), "question");

    private final List<Event> events = new ArrayList<>();
    private final RunContext context = new RunContext(
            new Models("m", "m", "google/gemini-decision-2"), Prompts.PRODUCTION, Observation.NONE, events::add, null);
    private StubServer server;
    private LanguageModel model;

    @BeforeEach
    void start() throws IOException {
        server = new StubServer();
        model = new SpringAiLanguageModel(server.url(), "gateway-key");
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void script(Object... answers) {
        Deque<Object> queue = new ArrayDeque<>(List.of(answers));
        server.on("/v1/chat/completions", request -> queue.remove());
    }

    @Test
    void structuredAnswerIsAskedForBySchemaAndParsed() {
        script(StubServer.chat("{\"reason\":\"r\",\"action\":\"replace\",\"order_id\":null,\"refund_eur\":0}"));
        Decision decision = model.structured(context, REQUEST, Decision.class);
        assertThat(decision).isEqualTo(new Decision("r", Action.REPLACE, null, 0));

        var sent = server.requests.getFirst();
        assertThat(sent.headers().get("Authorization")).containsExactly("Bearer gateway-key");
        assertThat(sent.body().path("model").asString()).isEqualTo("m");
        assertThat(sent.body().path("temperature").asDouble()).isZero();
        assertThat(sent.body().path("seed").asInt()).isEqualTo(42);
        assertThat(sent.body().at("/response_format/json_schema/strict").asBoolean()).isTrue();
        assertThat(sent.body().at("/response_format/json_schema/schema/properties").has("refund_eur")).isTrue();
        assertThat(sent.body().at("/messages/0/role").asString()).isEqualTo("system");
        assertThat(events).extracting(Event::kind).containsExactly("model", "model_end");
        assertThat(events.getLast().text()).matches("Model answered in \\d+\\.\\d s, 5 tokens");
    }

    @Test
    void answerOfWrongShapeIsUnreadable() {
        script(StubServer.chat("no idea"), StubServer.chat("{\"reason\":\"r\"}"),
                StubServer.chat("{\"reason\":\"r\",\"action\":\"other\",\"order_id\":null,\"refund_eur\":0}"));
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> model.structured(context, REQUEST, Decision.class))
                    .isInstanceOf(UnreadableAnswerException.class);
        }
    }

    @Test
    void agentCallsToolsAndSurvivesItsOwnMistakes() {
        script(
                StubServer.callTool("made_up", "{}"),
                StubServer.callTool("get_order", "{\"number\":1}"),
                StubServer.callTool("get_order", "{\"order_id\":\"1001\"}"),
                StubServer.chat("DONE"));
        Tool tool = new Tool("get_order", "description", "order_id", id -> "order " + id);
        var outputs = model.useTools(context, REQUEST, List.of(tool), 5);
        assertThat(outputs).containsExactly(new LanguageModel.ToolOutput("get_order", "order 1001"));
        assertThat(server.requests.getFirst().body().at("/tools/0/function/name").asString()).isEqualTo("get_order");
        assertThat(server.requests.getLast().body().path("messages").valueStream()
                        .filter(message -> message.path("role").asString().equals("tool"))
                        .map(message -> message.path("content").asString()))
                .containsExactly("Tool made_up does not exist.", "Missing parameter order_id.", "order 1001");
        assertThat(events).extracting(Event::text)
                .contains("Calling tool get_order(order_id=\"1001\")")
                .anyMatch(text -> text.matches("Tool get_order returned a result in .* s"))
                .anyMatch(text -> text.endsWith("wants to call get_order(order_id=\"1001\")"));
    }

    @Test
    void agentStopsAfterTheLimit() {
        server.on("/v1/chat/completions", request -> StubServer.callTool("t", "{\"p\":\"x\"}"));
        assertThat(model.useTools(context, REQUEST, List.of(new Tool("t", "t", "p", x -> x)), 5)).hasSize(5);
        assertThat(server.requests).hasSize(5);
    }

    private DecisionModel decider() {
        return new GeminiDecisionModel(RestClient.builder()
                .baseUrl(server.url())
                .configureMessageConverters(converters -> converters.registerDefaults()
                        .withJsonConverter(new JacksonJsonHttpMessageConverter(Json.MAPPER)))
                .build());
    }

    @Test
    void decisionModelAnswersQuestions() {
        server.on("/gemini/v1beta/decisions", request -> Map.of(
                "answers", Map.of("action", Map.of("choice", "replace", "confidence", 0.98)),
                "usage", Map.of("total_input_tokens", 12)));
        var answers = decider().ask(
                context, "input", Map.of("action", Question.choice("what?", Map.of("replace", "v"))));
        assertThat(answers.get("action").choice()).isEqualTo("replace");
        var body = server.requests.getFirst().body();
        assertThat(body.path("model").asString()).isEqualTo("gemini-decision-2");
        assertThat(body.at("/questions/action/criteria/replace").asString()).isEqualTo("v");
        assertThat(events.getLast().text()).endsWith("action: replace 98%");
    }

    @Test
    void unusableDecisionModelIsReported() {
        Map<String, Question> questions = Map.of("on_topic", Question.yesNo("yes?"));
        assertThatThrownBy(() -> decider().ask(context, "v", questions))
                .isInstanceOf(DecisionModel.UnavailableException.class);
        server.on("/gemini/v1beta/decisions", request -> Map.of("answers", Map.of()));
        assertThatThrownBy(() -> decider().ask(context, "v", questions)).hasMessageContaining("on_topic");
        assertThat(events).extracting(Event::kind).containsExactly("error", "error");
    }

    private LangfuseClient langfuse() {
        return LangfuseClient.builder().url(server.url()).credentials("pk", "sk").maxRetries(0).build();
    }

    @Test
    void promptsAreRefreshedAndOutageKeepsTheLastKnownVersion() {
        server.on("/api/public/v2/prompts/draft", request -> Map.of(
                "type", "text", "name", "draft", "version", 4, "prompt", "text from Langfuse", "config", Map.of(),
                "labels", List.of("production"), "tags", List.of()));
        LangfusePrompts prompts = new LangfusePrompts(langfuse());
        prompts.refresh(List.of("triage", "draft"), "production");
        assertThat(prompts.find("draft", "production")).contains(new PromptText("draft", "text from Langfuse", 4));
        assertThat(prompts.find("triage", "production")).isEmpty();
        assertThat(server.requests.getLast().path()).contains("label=production");

        server.close();
        prompts.refresh(List.of("draft"), "production");
        assertThat(prompts.find("draft", "production")).isPresent();
    }

    @Test
    void onlyMissingPromptsArePublished() {
        server.on("/api/public/v2/prompts", request -> request.path().contains("/triage")
                ? new StubServer.Response(404, Map.of("message", "missing"))
                : Map.of("type", "text", "name", "x", "version", 1, "prompt", "p", "config", Map.of(),
                        "labels", List.of(), "tags", List.of()));
        assertThat(new LangfusePrompts(langfuse()).publishMissing(Map.of("triage", "a", "draft", "b")))
                .containsExactly("triage");
    }

    @Test
    void scoresAreSentWithTheirType() {
        server.on("/api/public/scores", request -> Map.of("id", "s"));
        try (LangfuseTracing tracing = new LangfuseTracing(langfuse(), InMemorySpanExporter.create(), null)) {
            tracing.score("abc", "without_human", true, null);
            tracing.score("abc", "outcome", "sent", "why");
        }
        assertThat(server.requests).extracting(request -> request.body().path("dataType").asString())
                .containsExactly("BOOLEAN", "CATEGORICAL");
        assertThat(server.requests.getFirst().body().path("value").asDouble()).isEqualTo(1.0);
        assertThat(server.requests.getLast().body().path("traceId").asString()).isEqualTo("abc");
    }

    @Test
    void ticketIsTheRootOfItsTrace() {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        Ticket ticket = Ticket.queued("0af7651916cd43dd8448eb211c80319c", "anna@example.com", "Hello", 0, null, true);
        try (LangfuseTracing tracing = new LangfuseTracing(langfuse(), exporter, null)) {
            tracing.ticket(ticket).close();
            tracing.flush();
            assertThat(exporter.getFinishedSpanItems().getFirst().getAttributes().asMap())
                    .containsEntry(AttributeKey.booleanKey("langfuse.internal.as_root"), true)
                    .containsEntry(AttributeKey.booleanKey("langfuse.internal.is_app_root"), true);
        }
    }
}
