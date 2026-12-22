package ticketagent.infrastructure;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;

/** Stands in for LiteLLM, Ollama and Langfuse. Remembers requests and answers by path. */
public class StubServer implements AutoCloseable {
    public record Request(String path, Map<String, List<String>> headers, JsonNode body) {}

    public record Response(int status, Object body) {}

    public final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Map<String, Function<Request, Object>> routes = new ConcurrentHashMap<>();
    private final HttpServer server;

    public StubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            Request request = new Request(
                    exchange.getRequestURI().toString(),
                    exchange.getRequestHeaders(),
                    body.length == 0 ? null : Json.MAPPER.readTree(body));
            requests.add(request);
            Object answer = routes.entrySet().stream()
                    .filter(route -> request.path().startsWith(route.getKey()))
                    .findFirst()
                    .map(route -> route.getValue().apply(request))
                    .orElse(new Response(404, Map.of("message", "not found")));
            Response response = answer instanceof Response given ? given : new Response(200, answer);
            byte[] json = Json.MAPPER.writeValueAsString(response.body()).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(response.status(), json.length);
            exchange.getResponseBody().write(json);
            exchange.close();
        });
        server.start();
    }

    public StubServer on(String path, Function<Request, Object> answer) {
        routes.put(path, answer);
        return this;
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** A chat model's answer with text. */
    public static Object chat(String content) {
        return completion(Map.of("role", "assistant", "content", content), "stop");
    }

    /** The model wants to call a tool. */
    public static Object callTool(String name, String arguments) {
        return completion(Map.of("role", "assistant", "content", "", "tool_calls", List.of(Map.of(
                "id", "1", "type", "function", "function", Map.of("name", name, "arguments", arguments)))),
                "tool_calls");
    }

    private static Object completion(Object message, String reason) {
        return Map.of(
                "id", "x", "object", "chat.completion", "created", 1, "model", "m",
                "choices", List.of(Map.of("index", 0, "finish_reason", reason, "message", message)),
                "usage", Map.of("prompt_tokens", 10, "completion_tokens", 5, "total_tokens", 15));
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
