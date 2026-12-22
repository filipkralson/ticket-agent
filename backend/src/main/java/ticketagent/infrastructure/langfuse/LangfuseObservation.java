package ticketagent.infrastructure.langfuse;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import java.util.Locale;
import java.util.Map;
import ticketagent.application.port.Observation;
import ticketagent.application.port.PromptText;
import ticketagent.infrastructure.Json;

/**
 * A span with the attributes by which Langfuse recognises a model call, a prompt and tokens.
 *
 * @see <a href="https://langfuse.com/integrations/native/opentelemetry">attribute mapping</a>
 */
class LangfuseObservation implements Observation {
    private static final String PREFIX = "langfuse.observation.";

    private final Tracer tracer;
    private final Context context;
    /** The trace name, customer and tags must be on every span, otherwise they cannot be used as filters. */
    private final Attributes shared;
    private final Span span;

    LangfuseObservation(
            Tracer tracer, Context parent, Attributes shared, Kind kind, String name, Object input) {
        this.tracer = tracer;
        this.shared = shared;
        this.span = tracer.spanBuilder(name)
                .setParent(parent)
                .setAllAttributes(shared)
                .setAttribute(PREFIX + "type", kind.name().toLowerCase(Locale.ROOT))
                .startSpan();
        this.context = parent.with(span);
        if (input != null) {
            span.setAttribute(PREFIX + "input", json(input));
        }
    }

    Span span() {
        return span;
    }

    @Override
    public Observation child(Kind kind, String name, Object input) {
        return new LangfuseObservation(tracer, context, shared, kind, name, input);
    }

    @Override
    public void model(String name) {
        span.setAttribute(PREFIX + "model.name", name);
    }

    @Override
    public void prompt(PromptText prompt) {
        if (prompt.version() != null) {
            span.setAttribute(PREFIX + "prompt.name", prompt.name());
            span.setAttribute(PREFIX + "prompt.version", prompt.version());
        }
    }

    @Override
    public void tokens(long input, long output) {
        span.setAttribute(PREFIX + "usage_details", json(Map.of("input", input, "output", output)));
    }

    @Override
    public void output(Object value) {
        span.setAttribute(PREFIX + "output", json(value));
    }

    @Override
    public void failed(String message) {
        String text = String.valueOf(message);
        span.setAttribute(PREFIX + "level", "ERROR");
        span.setAttribute(PREFIX + "status_message", text);
        span.setStatus(StatusCode.ERROR, text);
    }

    @Override
    public void close() {
        span.end();
    }

    private static String json(Object value) {
        return value instanceof String text ? text : Json.MAPPER.writeValueAsString(value);
    }
}
