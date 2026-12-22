package ticketagent.application.port;

import java.util.Map;
import java.util.Optional;
import ticketagent.domain.Ticket;

/** Traces and scores of tickets. The ticket ID is also the trace ID. */
public interface Tracing {

    /** A place in another program's trace under which the run is recorded. */
    record Parent(String traceId, String spanId, Map<String, String> attributes) {}

    Observation ticket(Ticket ticket);

    Observation continued(Parent parent, String name, Object input);

    /** @param value Boolean, or the text of a category */
    void score(String ticketId, String name, Object value, String comment);

    /** The project URL in a browser. The trace of a ticket is under it at /traces/ID. */
    Optional<String> projectUrl();
}
