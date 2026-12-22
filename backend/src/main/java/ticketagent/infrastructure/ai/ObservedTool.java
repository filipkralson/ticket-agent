package ticketagent.infrastructure.ai;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import ticketagent.application.RunContext;
import ticketagent.application.port.LanguageModel.Tool;
import ticketagent.application.port.LanguageModel.ToolOutput;
import ticketagent.application.port.Observation;
import ticketagent.infrastructure.Json;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** A Spring AI tool that records every call in the activity log and in the trace. */
class ObservedTool implements ToolCallback {
    private final Tool tool;
    private final RunContext context;
    private final List<ToolOutput> outputs;

    ObservedTool(Tool tool, RunContext context, List<ToolOutput> outputs) {
        this.tool = tool;
        this.context = context;
        this.outputs = outputs;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        Map<String, Object> schema = Map.of(
                "type", "object",
                "properties", Map.of(tool.parameter(), Map.of("type", "string")),
                "required", List.of(tool.parameter()));
        return ToolDefinition.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(Json.MAPPER.writeValueAsString(schema))
                .build();
    }

    @Override
    public String call(String arguments) {
        context.log("tool", "Calling tool " + show(tool.name(), arguments), "");
        long started = System.nanoTime();
        try (Observation span = context.observation().child(Observation.Kind.TOOL, tool.name(), arguments)) {
            try {
                String result = tool.run().apply(argument(arguments));
                span.output(result);
                context.log(
                        "tool_end",
                        "Tool " + tool.name() + " returned a result in " + SpringAiLanguageModel.seconds(started),
                        result);
                outputs.add(new ToolOutput(tool.name(), result));
                return result;
            } catch (InvalidArgumentsException error) {
                span.failed(error.getMessage());
                context.log("error", "Tool " + tool.name() + " failed: " + error.getMessage(), "");
                return error.getMessage(); // the model can correct itself
            } catch (RuntimeException error) {
                span.failed(error.getMessage());
                context.log("error", "Tool " + tool.name() + " failed: " + error.getMessage(), "");
                throw error;
            }
        }
    }

    private String argument(String arguments) {
        try {
            JsonNode value = Json.MAPPER.readTree(arguments).path(tool.parameter());
            if (value.isValueNode() && !value.isNull()) {
                return value.asString();
            }
        } catch (JacksonException error) {
            throw new InvalidArgumentsException("The arguments are not valid JSON.");
        }
        throw new InvalidArgumentsException("Missing parameter " + tool.parameter() + ".");
    }

    /** The call as a human reads it: get_order(order_id="1001"). */
    static String show(String name, String arguments) {
        try {
            return name + Json.MAPPER.readTree(arguments).properties().stream()
                    .map(field -> field.getKey() + "=" + field.getValue())
                    .collect(Collectors.joining(", ", "(", ")"));
        } catch (JacksonException error) {
            return name + "(" + arguments + ")";
        }
    }

    private static class InvalidArgumentsException extends RuntimeException {
        InvalidArgumentsException(String message) {
            super(message);
        }
    }
}
