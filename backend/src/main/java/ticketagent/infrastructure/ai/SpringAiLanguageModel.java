package ticketagent.infrastructure.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatModel.ResponseFormat;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.tool.ToolCallback;
import ticketagent.application.RunContext;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.Observation;
import ticketagent.infrastructure.Json;
import tools.jackson.core.JacksonException;

/**
 * Chat models through the LiteLLM gateway (litellm.yaml). The application knows only their names in the gateway, so
 * switching between a local run and an API is a change of one name.
 */
public class SpringAiLanguageModel implements LanguageModel {
    private final String gatewayUrl;
    private final String gatewayKey;
    private final ToolCallingManager toolCalling = ToolCallingManager.builder()
            .toolCallbackResolver(UnknownTool::new)
            .resolutionFallbackEnabled(true)
            .build();
    private final Map<String, OpenAiChatModel> models = new ConcurrentHashMap<>();
    private final Map<Class<?>, String> schemas = new ConcurrentHashMap<>();

    public SpringAiLanguageModel(String gatewayUrl, String gatewayKey) {
        this.gatewayUrl = gatewayUrl;
        this.gatewayKey = gatewayKey;
    }

    @Override
    public String text(RunContext context, Request request) {
        return textOf(call(context, request, messages(request), options -> options).getResult().getOutput());
    }

    @Override
    public <T> T structured(RunContext context, Request request, Class<T> type) {
        ResponseFormat format = ResponseFormat.builder()
                .type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(schemas.computeIfAbsent(type, SpringAiLanguageModel::schema))
                .strict(true)
                .build();
        String answer = textOf(call(context, request, messages(request), options -> options.responseFormat(format))
                .getResult()
                .getOutput());
        try {
            T value = Json.MAPPER.readValue(answer, type);
            if (value != null) {
                return value;
            }
        } catch (JacksonException error) {
            throw new UnreadableAnswerException(error.getOriginalMessage(), error);
        }
        throw new UnreadableAnswerException("empty answer", null);
    }

    @Override
    public List<ToolOutput> useTools(RunContext context, Request request, List<Tool> tools, int maxCalls) {
        List<ToolOutput> outputs = new ArrayList<>();
        List<ToolCallback> callbacks = tools.stream()
                .<ToolCallback>map(tool -> new ObservedTool(tool, context, outputs))
                .toList();
        List<Message> conversation = messages(request);
        for (int i = 0; i < maxCalls; i++) {
            ChatResponse response =
                    call(context, request, conversation, options -> options.toolCallbacks(callbacks));
            if (!response.hasToolCalls()) {
                break;
            }
            Prompt asked = new Prompt(
                    conversation, options(request.model()).toolCallbacks(callbacks).build());
            conversation = toolCalling.executeToolCalls(asked, response).conversationHistory();
        }
        return outputs;
    }

    private ChatResponse call(
            RunContext context,
            Request request,
            List<Message> messages,
            Function<OpenAiChatOptions.Builder, OpenAiChatOptions.Builder> extra) {
        String name = request.model();
        context.log("model", "Calling model " + name, messages.stream()
                .map(message -> "[" + message.getMessageType().getValue() + "]\n" + content(message))
                .collect(Collectors.joining("\n\n")));
        long started = System.nanoTime();
        try (Observation span = context.observation().child(
                Observation.Kind.GENERATION, name, messages.stream().map(SpringAiLanguageModel::trace).toList())) {
            span.model(name);
            span.prompt(request.system());
            try {
                ChatResponse response =
                        model(name).call(new Prompt(messages, extra.apply(options(name)).build()));
                if (response.getResult() == null) {
                    throw new IllegalStateException("the model returned no answer");
                }
                AssistantMessage message = response.getResult().getOutput();
                Usage usage = response.getMetadata().getUsage();
                span.tokens(usage.getPromptTokens(), usage.getCompletionTokens());
                span.output(trace(message));
                String wants = message.hasToolCalls() ? ", wants to call " + toolCalls(message) : "";
                context.log("model_end", "Model answered in %s, %d tokens%s"
                        .formatted(seconds(started), usage.getCompletionTokens(), wants), textOf(message));
                return response;
            } catch (RuntimeException error) {
                span.failed(error.getMessage());
                context.log("error", "Model " + name + " failed: " + error.getMessage(), "");
                throw error;
            }
        }
    }

    private OpenAiChatModel model(String name) {
        return models.computeIfAbsent(
                name, key -> OpenAiChatModel.builder().options(options(key).build()).build());
    }

    private OpenAiChatOptions.Builder options(String name) {
        return OpenAiChatOptions.builder()
                .baseUrl(gatewayUrl + "/v1")
                .apiKey(gatewayKey) // only the gateway knows the provider keys
                .model(name)
                .temperature(0.0)
                .seed(42)
                .timeout(Duration.ofSeconds(180))
                // The free tier returns 429 over the limit, the client waits and tries again.
                .maxRetries(3);
    }

    private static List<Message> messages(Request request) {
        return List.of(new SystemMessage(request.system().text()), new UserMessage(request.user()));
    }

    static String seconds(long startedNanos) {
        return String.format(Locale.ROOT, "%.1f s", (System.nanoTime() - startedNanos) / 1e9);
    }

    private static String textOf(Message message) {
        return message.getText() == null ? "" : message.getText();
    }

    private static String content(Message message) {
        if (message instanceof ToolResponseMessage tools) {
            return tools.getResponses().stream()
                    .map(ToolResponseMessage.ToolResponse::responseData)
                    .collect(Collectors.joining("\n"));
        }
        String text = textOf(message);
        return text.isEmpty() && message instanceof AssistantMessage assistant ? toolCalls(assistant) : text;
    }

    private static String toolCalls(AssistantMessage message) {
        return message.getToolCalls().stream()
                .map(call -> ObservedTool.show(call.name(), call.arguments()))
                .collect(Collectors.joining(", "));
    }

    /** A message in the shape Langfuse can show as a conversation. */
    private static Map<String, Object> trace(Message message) {
        Map<String, Object> shown = new LinkedHashMap<>();
        shown.put("role", message.getMessageType().getValue());
        shown.put("content", message instanceof ToolResponseMessage ? content(message) : textOf(message));
        if (message instanceof AssistantMessage assistant && assistant.hasToolCalls()) {
            shown.put("tool_calls", assistant.getToolCalls());
        }
        return shown;
    }

    private static String schema(Class<?> type) {
        String name = type.getSimpleName().replaceAll("(?<=[a-z])(?=[A-Z])", "_").toLowerCase(Locale.ROOT);
        try (InputStream file = SpringAiLanguageModel.class.getResourceAsStream("/schemas/" + name + ".json")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
