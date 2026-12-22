package ticketagent.application.port;

/** One record in a trace: a step, a model call or a tool call. Closing it ends it. */
public interface Observation extends AutoCloseable {

    enum Kind { SPAN, AGENT, GENERATION, TOOL }

    /** When tracing is off. */
    Observation NONE = new Observation() {};

    default Observation child(Kind kind, String name, Object input) {
        return this;
    }

    default void model(String name) {}

    /** Lets the trace show which prompt version the call came from. */
    default void prompt(PromptText prompt) {}

    default void tokens(long input, long output) {}

    default void output(Object value) {}

    default void failed(String message) {}

    @Override
    default void close() {}
}
