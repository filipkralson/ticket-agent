package ticketagent.application.port;

import java.util.List;
import java.util.function.UnaryOperator;
import ticketagent.application.RunContext;

public interface LanguageModel {

    record Request(String model, PromptText system, String user) {}

    /** A tool with one text parameter. What the model must not influence is already inside the tool. */
    record Tool(String name, String description, String parameter, UnaryOperator<String> run) {}

    record ToolOutput(String tool, String content) {}

    /** The model's answer does not have the requested shape. */
    class UnreadableAnswerException extends RuntimeException {
        public UnreadableAnswerException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    String text(RunContext context, Request request);

    <T> T structured(RunContext context, Request request, Class<T> type) throws UnreadableAnswerException;

    /** Agent: the model calls tools until it has enough, for at most maxCalls model calls. */
    List<ToolOutput> useTools(RunContext context, Request request, List<Tool> tools, int maxCalls);
}
