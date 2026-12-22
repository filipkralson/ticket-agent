package ticketagent;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import ticketagent.infrastructure.Json;
import ticketagent.infrastructure.StubServer;
import tools.jackson.databind.JsonNode;

/** The whole application over HTTP, only the models answer from a script. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApplicationTest {
    @TempDir
    static Path folder;

    static StubServer models;

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) throws IOException {
        models = new StubServer()
                .on("/v1/chat/completions", request -> answer(request.body()))
                .on("/api/embed", request -> java.util.Map.of(
                        "model", "bge-m3",
                        "embeddings", Collections.nCopies(
                                Math.max(1, request.body().path("input").size()), List.of(0.1, 0.2))));
        registry.add("agent.database", () -> folder.resolve("t.sqlite").toString());
        registry.add("agent.gateway.url", models::url);
        registry.add("agent.gateway.key", () -> "k");
        registry.add("agent.ollama-url", models::url);
        registry.add("agent.langfuse.url", () -> "");
    }

    @AfterAll
    static void stop() {
        models.close();
    }

    private static Object answer(JsonNode request) {
        if (request.has("tools")) {
            return request.path("messages").size() == 2
                    ? StubServer.callTool("search_policies", "{\"query\":\"invoice\"}")
                    : StubServer.chat("DONE");
        }
        JsonNode fields = request.at("/response_format/json_schema/schema/properties");
        if (fields.has("category")) {
            return StubServer.chat("{\"reason\":\"r\",\"category\":\"question\"}");
        }
        if (fields.has("refund_eur")) {
            return StubServer.chat(
                    "{\"reason\":\"r\",\"action\":\"reply_only\",\"order_id\":null,\"refund_eur\":0}");
        }
        if (fields.has("correct_action")) {
            return StubServer.chat("{\"rule\":\"r\",\"comparison\":\"c\",\"entitlement\":\"e\","
                    + "\"correct_action\":\"reply_only\"}");
        }
        if (fields.has("claims")) {
            return StubServer.chat(
                    "{\"claims\":[],\"announced_action\":\"reply_only\",\"answers_question\":\"yes\"}");
        }
        return StubServer.chat("The invoice is in your account.");
    }

    private JsonNode call(String path, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json");
        if (body != null) {
            request.POST(HttpRequest.BodyPublishers.ofString(body));
        }
        String response = HttpClient.newHttpClient()
                .send(request.build(), HttpResponse.BodyHandlers.ofString())
                .body();
        return Json.MAPPER.readTree(response);
    }

    @Test
    void ticketGoesThroughTheWholeApplication() throws Exception {
        String id = call("/api/tickets", "{\"email\":\"anna@example.com\",\"text\":\"Where is the invoice?\"}")
                .path("id").asString();
        JsonNode ticket = call("/api/tickets/" + id, null);
        for (int i = 0; i < 500 && !ticket.path("status").asString().equals("sent"); i++) {
            Thread.sleep(20);
            ticket = call("/api/tickets/" + id, null);
        }
        assertThat(ticket.toString()).isEqualTo("{\"status\":\"sent\",\"reply\":\"The invoice is in your account.\"}");
        assertThat(call("/api/operator/stats", null).at("/tickets/0/outcome").asString()).isEqualTo("automatic");
        assertThat(call("/api/demo", null).at("/accounts/anna@example.com/0").asString())
                .isEqualTo("1001 Aura over-ear headphones");
    }

    @Test
    void singleStepsCanBeEvaluated() throws Exception {
        String setup = ",\"models\":{\"worker\":\"w\",\"judge\":\"j\",\"decision\":\"\"},"
                + "\"prompt_label\":\"production\"}";
        assertThat(call("/internal/evaluate/triage", "{\"input\":{\"text\":\"t\"}" + setup)
                .path("category").asString()).isEqualTo("question");
        assertThat(call("/internal/evaluate/workflow",
                        "{\"input\":{\"email\":\"anna@example.com\",\"text\":\"t\",\"id\":\"x\"}" + setup)
                .path("outcome").asString()).isEqualTo("sent");
        assertThat(call("/internal/evaluate/judge_decision", """
                        {"input":{"email":"anna@example.com","order":"1001","articles":["returns"],"text":"t",
                        "decision":{"action":"reply_only","refund_eur":0,"reason":"r"}}""" + setup)
                .path("passed").asBoolean()).isTrue();
    }

    /** The proxy sees a customer path, the server could read it as an operator page. */
    @ParameterizedTest
    @ValueSource(strings = {
        "/api/tickets/..;/operator/tickets",
        "/api/tickets/..;x=1/operator/stats",
        "/api/tickets/../operator/tickets",
        "/api/tickets/%2e%2e/operator/tickets",
        "/api/tickets/..%2foperator/tickets",
        "/api/demo/..;/..;/internal/settings",
        "/api//operator/tickets",
        "/internal/settings"
    })
    void customerCannotReachOtherPagesByTrickyPath(String path) throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) { // an HTTP client would normalise the path itself
            socket.getOutputStream().write(("GET " + path
                    + " HTTP/1.1\r\nHost: a\r\nX-Forwarded-For: 10.0.0.1\r\nConnection: close\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(response).matches("(?s)HTTP/1.1 40[04].*").doesNotContain("waiting", "models");
        }
    }
}
