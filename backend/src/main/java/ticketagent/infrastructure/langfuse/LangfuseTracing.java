package ticketagent.infrastructure.langfuse;

import com.langfuse.client.LangfuseClient;
import com.langfuse.client.resources.commons.types.CreateScoreValue;
import com.langfuse.client.resources.commons.types.ScoreDataType;
import com.langfuse.client.resources.score.types.CreateScoreRequest;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.IdGenerator;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ticketagent.application.port.Observation;
import ticketagent.application.port.Tracing;
import ticketagent.domain.Models;
import ticketagent.domain.Ticket;

/**
 * Traces through OpenTelemetry and scores through the Langfuse API. An approval an hour later joins the same trace,
 * because the ticket ID is also the trace ID. Sending runs in the background: tickets are not delayed when Langfuse is
 * down.
 */
public class LangfuseTracing implements Tracing, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(LangfuseTracing.class);
    private static final AttributeKey<Boolean> AS_ROOT = AttributeKey.booleanKey("langfuse.internal.as_root");
    /** Without it the filter of whole traces in Langfuse does not find tickets. */
    private static final AttributeKey<Boolean> IS_APP_ROOT = AttributeKey.booleanKey("langfuse.internal.is_app_root");

    private final LangfuseClient client;
    private final String projectUrl;
    private final SdkTracerProvider provider;
    private final Tracer tracer;
    private final ExecutorService scores =
            Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("scores").factory());

    public LangfuseTracing(LangfuseClient client, SpanExporter exporter, String projectUrl) {
        this.client = client;
        this.projectUrl = projectUrl;
        this.provider = SdkTracerProvider.builder()
                .addSpanProcessor(BatchSpanProcessor.builder(exporter)
                        .setExporterTimeout(30, TimeUnit.SECONDS)
                        .build())
                .build();
        this.tracer = provider.get("ticket-agent");
    }

    @Override
    public Observation ticket(Ticket ticket) {
        Attributes shared = Attributes.builder()
                .put("langfuse.trace.name", "ticket")
                .put("user.id", ticket.email())
                .put(AttributeKey.stringArrayKey("langfuse.trace.tags"), tags(ticket.models()))
                .build();
        Observation root = new LangfuseObservation(
                tracer,
                under(ticket.id(), IdGenerator.random().generateSpanId()),
                shared,
                Observation.Kind.AGENT,
                "ticket",
                ticket.text());
        ((LangfuseObservation) root).span().setAttribute(AS_ROOT, true).setAttribute(IS_APP_ROOT, true);
        return root;
    }

    @Override
    public Observation continued(Parent parent, String name, Object input) {
        if (parent == null) {
            return Observation.NONE;
        }
        AttributesBuilder shared = Attributes.builder();
        parent.attributes().forEach(shared::put);
        return new LangfuseObservation(
                tracer,
                under(parent.traceId(), parent.spanId()),
                shared.build(),
                Observation.Kind.SPAN,
                name,
                input);
    }

    @Override
    public void score(String ticketId, String name, Object value, String comment) {
        boolean yesNo = value instanceof Boolean;
        CreateScoreRequest score = CreateScoreRequest.builder()
                .name(name)
                .value(yesNo ? CreateScoreValue.of((Boolean) value ? 1.0 : 0.0) : CreateScoreValue.of(value.toString()))
                .traceId(ticketId)
                .dataType(yesNo ? ScoreDataType.BOOLEAN : ScoreDataType.CATEGORICAL)
                .comment(Optional.ofNullable(comment))
                .build();
        scores.execute(() -> {
            try {
                client.score().create(score);
            } catch (RuntimeException error) {
                log.warn("Score {} could not be sent: {}", name, error.getMessage());
            }
        });
    }

    @Override
    public Optional<String> projectUrl() {
        return Optional.ofNullable(projectUrl);
    }

    /** Sends what is still waiting before the end. */
    @Override
    public void close() {
        scores.shutdown();
        try {
            scores.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        provider.shutdown().join(10, TimeUnit.SECONDS);
    }

    public void flush() {
        provider.forceFlush().join(10, TimeUnit.SECONDS);
    }

    private static Context under(String traceId, String spanId) {
        return Context.root().with(Span.wrap(SpanContext.createFromRemoteParent(
                traceId, spanId, TraceFlags.getSampled(), TraceState.getDefault())));
    }

    private static List<String> tags(Models models) {
        List<String> tags = new ArrayList<>();
        if (models != null) {
            Map.of("worker", String.valueOf(models.worker()), "judge", String.valueOf(models.judge()))
                    .forEach((role, name) -> tags.add(role + ":" + name));
            if (models.usesDecisionModel()) {
                tags.add("decision:" + models.decision());
            }
        }
        return tags;
    }
}
