package ticketagent.infrastructure.ai;

import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/** A model sometimes makes up a tool. That must not fail the ticket, the model is told that the tool does not exist. */
class UnknownTool implements ToolCallback {
    private final String name;

    UnknownTool(String name) {
        this.name = name;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
    }

    @Override
    public String call(String arguments) {
        return "Tool " + name + " does not exist.";
    }
}
