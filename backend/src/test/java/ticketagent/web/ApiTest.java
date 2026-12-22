package ticketagent.web;

import static org.assertj.core.api.Assertions.assertThat;
import static ticketagent.application.ScriptedModel.answering;
import static ticketagent.application.ScriptedModel.decision;
import static ticketagent.application.ScriptedModel.judged;
import static ticketagent.application.ScriptedModel.justReply;
import static ticketagent.application.ScriptedModel.replyJudged;
import static ticketagent.application.ScriptedModel.triage;
import static ticketagent.domain.Action.REFUND;
import static ticketagent.domain.Action.REPLY_ONLY;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import org.bsc.langgraph4j.checkpoint.SQLiteSaver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ticketagent.application.ModelChoice;
import ticketagent.application.ScriptedModel;
import ticketagent.application.TestKit;
import ticketagent.application.TicketService;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.PromptText;
import ticketagent.application.port.Tracing;
import ticketagent.domain.Category;
import ticketagent.domain.Models;
import ticketagent.domain.Status;
import ticketagent.domain.Ticket;
import ticketagent.infrastructure.Json;
import ticketagent.infrastructure.graph.LangGraphWorkflow;
import ticketagent.infrastructure.langfuse.LangfuseOff;
import ticketagent.infrastructure.langfuse.LangfuseTracing;
import ticketagent.infrastructure.storage.SqliteTicketRepository;
import tools.jackson.databind.JsonNode;

/** The API with the real graph and SQLite. Restart = a new application over the same file. */
class ApiTest {
    private static final Models DEFAULTS = new Models("local/a", "local/a", "");

    @TempDir
    Path folder;

    private String database;

    @BeforeEach
    void database() {
        database = folder.resolve("t.sqlite").toString();
    }

    private record Reply(int status, JsonNode body) {}

    private class Api {
        final MockMvc mvc;

        Api(ScriptedModel worker, ScriptedModel judge) throws Exception {
            this(worker, judge, new LangfuseOff(), new LangfuseOff());
        }

        Api(ScriptedModel worker, ScriptedModel judge, PromptRepository prompts, Tracing tracing) throws Exception {
            TestKit kit = new TestKit(worker, judge, (c, i, q) -> Map.of(), prompts);
            var source = SqliteTicketRepository.open(database);
            var repository = new SqliteTicketRepository(source);
            var workflow = new LangGraphWorkflow(kit.steps, SQLiteSaver.builder()
                    .datasource(source)
                    .stateSerializer(LangGraphWorkflow.stateSerializer())
                    .createTables(true)
                    .build());
            var models = new ModelChoice(
                    () -> List.of("local/a", "google/b"), repository, DEFAULTS, List.of("google/gemini-decision-2"));
            var tickets = new TicketService(workflow, repository, tracing, kit.prompts, models, kit.shop,
                    Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().factory())::execute);
            mvc = MockMvcBuilders.standaloneSetup(
                            new CustomerController(tickets, kit.shop),
                            new OperatorController(tickets, models, tracing))
                    .setControllerAdvice(new ErrorHandler())
                    .setMessageConverters(new JacksonJsonHttpMessageConverter(Json.MAPPER))
                    .build();
            tickets.resumeUnfinished();
        }

        Reply send(MockHttpServletRequestBuilder request) throws Exception {
            MockHttpServletResponse response = mvc.perform(request).andReturn().getResponse();
            return new Reply(response.getStatus(),
                    Json.MAPPER.readTree(new String(response.getContentAsByteArray(), "UTF-8")));
        }

        JsonNode get(String path, Object... values) throws Exception {
            return send(MockMvcRequestBuilders.get(path, values)).body();
        }

        Reply post(String path, Object body) throws Exception {
            return send(json(MockMvcRequestBuilders.post(path), body));
        }

        Reply put(String path, Object body) throws Exception {
            return send(json(MockMvcRequestBuilders.put(path), body));
        }

        private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body) {
            return request.contentType(MediaType.APPLICATION_JSON).content(Json.MAPPER.writeValueAsBytes(body));
        }

        String submit() throws Exception {
            Reply reply = post("/api/tickets", Map.of("email", "anna@example.com", "text", "I want to return 1001"));
            assertThat(reply.status()).isEqualTo(201);
            return reply.body().path("id").asString();
        }

        JsonNode waitFor(String id, String status) throws Exception {
            JsonNode ticket = null;
            for (int i = 0; i < 500; i++) {
                ticket = get("/api/operator/tickets/" + id);
                if (ticket.path("status").asString().equals(status)) {
                    return ticket;
                }
                Thread.sleep(10);
            }
            throw new AssertionError("expected " + status + ": " + ticket);
        }
    }

    private static ScriptedModel refunding() {
        return answering(triage(Category.RETURN), decision(REFUND, 99)).writing("Draft");
    }

    private static ScriptedModel approvingRefund() {
        return answering(judged(REFUND), replyJudged(true, REFUND));
    }

    private static List<String> nodes(JsonNode ticket) {
        return ticket.path("steps").valueStream().map(step -> step.path("node").asString()).toList();
    }

    @Test
    void reviewEditsReplyOnceAndCustomerSeesOnlyTheResult() throws Exception {
        Api api = new Api(refunding(), approvingRefund());
        String id = api.submit();
        JsonNode ticket = api.waitFor(id, "awaiting_approval");
        assertThat(nodes(ticket)).containsExactly(
                "triage", "investigate", "decide", "judge_decision", "draft", "judge_reply", "human_review");
        assertThat(ticket.at("/steps/0/data").toString())
                .isEqualTo("{\"triage\":{\"reason\":\"r\",\"category\":\"return\"}}");
        assertThat(ticket.at("/steps/1/events/0/text").asString()).isEqualTo("Calling tool get_order");
        assertThat(ticket.at("/steps/2/data/decision/refund_eur").asInt()).isEqualTo(99);
        assertThat(ticket.at("/steps/6/seconds").isNull()).isTrue();
        assertThat(api.get("/api/tickets/" + id).toString())
                .isEqualTo("{\"status\":\"awaiting_approval\",\"reply\":null}");

        String url = "/api/operator/tickets/" + id + "/review";
        assertThat(api.post(url, Map.of("approved", true, "reply", "  ")).status()).isEqualTo(422);
        assertThat(api.post(url, Map.of("approved", true, "reply", "Edited")).status()).isEqualTo(202);
        assertThat(api.post(url, Map.of("approved", true, "reply", "Again")).status()).isEqualTo(409);
        assertThat(nodes(api.waitFor(id, "sent"))).endsWith("judge_reply", "human_review", "send").hasSize(8);
        assertThat(api.get("/api/tickets/" + id).toString())
                .isEqualTo("{\"status\":\"sent\",\"reply\":\"Edited\"}");
    }

    @Test
    void modelFailureIsReportedInsteadOfRunningForever() throws Exception {
        Api api = new Api(answering(new IllegalStateException("Ollama is down")), answering());
        assertThat(api.waitFor(api.submit(), "failed").path("error").asString())
                .isEqualTo("IllegalStateException: Ollama is down");
    }

    @Test
    void invalidRequestsAreExplained() throws Exception {
        Api api = new Api(answering(), answering());
        Reply unknown = api.post("/api/tickets", Map.of("email", "x@example.com", "text", "a"));
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.body().path("detail").asString()).isEqualTo("Unknown demo account.");
        assertThat(api.post("/api/tickets", Map.of("email", "anna@example.com", "text", " ")).status())
                .isEqualTo(422);
        assertThat(api.post("/api/tickets", Map.of("email", "anna@example.com", "text", "a".repeat(2001))).status())
                .isEqualTo(422);
        assertThat(api.send(MockMvcRequestBuilders.get("/api/tickets/none")).status()).isEqualTo(404);
    }

    @Test
    void operatorCanSwitchOnlyToModelsKnownToTheGateway() throws Exception {
        Api api = new Api(answering(), answering());
        assertThat(api.put("/api/operator/models", Map.of("worker", "local/a", "judge", "other")).status())
                .isEqualTo(422);
        assertThat(api.put("/api/operator/models", new Models("local/a", "google/b", "other")).status())
                .isEqualTo(422);
        Models choice = new Models("local/a", "google/b", "google/gemini-decision-2");
        assertThat(api.put("/api/operator/models", choice).status()).isEqualTo(200);
        assertThat(Json.MAPPER.treeToValue(api.get("/api/operator/tickets").path("models"), Models.class))
                .isEqualTo(choice);
    }

    @Test
    void waitingTicketAndModelChoiceSurviveRestart() throws Exception {
        Api before = new Api(refunding(), approvingRefund());
        before.put("/api/operator/models", new Models("local/a", "google/b", ""));
        String id = before.submit();
        JsonNode ticket = before.waitFor(id, "awaiting_approval");

        Api after = new Api(answering(), answering());
        assertThat(after.get("/api/operator/tickets").at("/models/judge").asString()).isEqualTo("google/b");
        assertThat(after.get("/api/operator/tickets/" + id)).isEqualTo(ticket);
        after.post("/api/operator/tickets/" + id + "/review", Map.of("approved", true, "reply", "Yes"));
        assertThat(after.waitFor(id, "sent").path("reply").asString()).isEqualTo("Yes");
    }

    @Test
    void ticketInterruptedByRestartContinuesFromLastFinishedStep() throws Exception {
        // The model fails while deciding; the record is then edited as if the process had ended mid-step.
        Api before = new Api(answering(triage(Category.QUESTION), new IllegalStateException("x")), answering());
        String id = before.submit();
        before.waitFor(id, "failed");
        var repository = new SqliteTicketRepository(SqliteTicketRepository.open(database));
        Ticket failed = null;
        for (int i = 0; i < 200 && (failed == null || failed.status() != Status.FAILED); i++) {
            failed = repository.all().getFirst(); // the disk is written only after the change in memory
            Thread.sleep(5);
        }
        repository.save(failed.running());

        Api after = new Api(
                answering(justReply()).writing("Reply"),
                answering(judged(REPLY_ONLY), replyJudged(true, REPLY_ONLY)));
        JsonNode ticket = after.waitFor(id, "sent");
        assertThat(nodes(ticket)).startsWith("triage", "investigate", "decide", "judge_decision").hasSize(7);
        assertThat(ticket.at("/steps/2/events").valueStream().map(event -> event.path("kind").asString()))
                .contains("restart");
    }

    @Test
    void queuedTicketWithoutOptionalFieldsIsReadAndStarted() throws Exception {
        var source = SqliteTicketRepository.open(database);
        new SqliteTicketRepository(source);
        // Older records have neither traced nor error.
        org.springframework.jdbc.core.simple.JdbcClient.create(source).sql("INSERT INTO tickets VALUES (?, ?)")
                .params("abc123", """
                        {"id": "abc123", "email": "anna@example.com", "text": "Hello", "created": 1.0,
                         "status": "queued", "current": null, "steps": [], "review": null, "reply": null,
                         "models": {}}""")
                .update();
        new Api(answering(triage(Category.SPAM)), answering()).waitFor("abc123", "closed_spam");
    }

    @Test
    void searchByIdEmailAndText() throws Exception {
        Api api = new Api(answering(triage(Category.SPAM)), answering());
        String id = api.submit();
        for (String query : List.of(id.substring(0, 8), id.toUpperCase(), "anna@", "RETURN")) {
            assertThat(api.get("/api/operator/tickets?q={q}", query).at("/tickets/0/id").asString()).isEqualTo(id);
        }
        assertThat(api.get("/api/operator/tickets?q={q}", "no such thing").path("tickets")).isEmpty();
    }

    @Test
    void waitingTicketIsListedEvenWhenSearchHidesIt() throws Exception {
        Api api = new Api(answering(triage(Category.LEGAL_THREAT)), answering());
        String id = api.submit();
        api.waitFor(id, "awaiting_approval");
        JsonNode desk = api.get("/api/operator/tickets?q=no-such-thing");
        assertThat(desk.path("tickets")).isEmpty();
        assertThat(desk.at("/waiting/0/id").asString()).isEqualTo(id);
        assertThat(desk.at("/waiting/0/category").asString()).isEqualTo("legal_threat");
        assertThat(desk.at("/waiting/0/waiting_since").asDouble()).isLessThanOrEqualTo(desk.path("now").asDouble());
    }

    @Test
    void traceUsesTicketIdAndCarriesModelCallsAndScores() throws Exception {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        Map<String, Object> scores = new ConcurrentHashMap<>();
        LangfuseTracing tracing = new LangfuseTracing(null, exporter, "http://langfuse/project/ticket-agent") {
            @Override
            public void score(String ticketId, String name, Object value, String comment) {
                scores.put(name, value);
            }
        };
        PromptRepository prompts = new LangfuseOff() {
            @Override
            public Optional<PromptText> find(String name, String label) {
                return Optional.of(new PromptText(name, "Edited {{signature}}", 7));
            }
        };
        Api api = new Api(
                answering(triage(Category.QUESTION), justReply()).writing("B"),
                answering(judged(REPLY_ONLY), replyJudged(true, REPLY_ONLY)),
                prompts,
                tracing);
        String id = api.submit();
        assertThat(api.waitFor(id, "sent").path("traced").asBoolean()).isTrue();
        for (int i = 0; i < 200 && scores.size() < 4; i++) {
            Thread.sleep(10);
        }
        tracing.flush();
        List<SpanData> spans = exporter.getFinishedSpanItems();
        assertThat(spans).extracting(SpanData::getTraceId).containsOnly(id);
        assertThat(spans).extracting(SpanData::getName).contains("ticket", "judge_reply", "send");
        assertThat(spans).allSatisfy(span -> assertThat(attribute(span, "user.id")).isEqualTo("anna@example.com"));
        List<SpanData> calls = spans.stream()
                .filter(span -> "generation".equals(attribute(span, "langfuse.observation.type")))
                .toList();
        assertThat(calls).hasSize(6).allSatisfy(span -> {
            assertThat(span.getAttributes().get(AttributeKey.longKey("langfuse.observation.prompt.version")))
                    .isEqualTo(7);
            assertThat(attribute(span, "langfuse.observation.input")).isEqualTo("Edited Customer Support");
        });
        assertThat(new HashMap<>(scores)).isEqualTo(Map.of(
                "decision_check", true, "reply_check", true, "outcome", "sent", "without_human", true));
    }

    private static String attribute(SpanData span, String name) {
        return span.getAttributes().get(AttributeKey.stringKey(name));
    }
}
