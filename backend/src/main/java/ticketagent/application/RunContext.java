package ticketagent.application;

import java.util.function.Consumer;
import ticketagent.application.port.Observation;
import ticketagent.domain.Event;
import ticketagent.domain.Models;
import ticketagent.domain.ReviewAnswer;

/**
 * What belongs to one run: the chosen models, prompt versions, the place in the trace and the activity log.
 *
 * @param answer the human's answer, or null until there is one
 */
public record RunContext(
        Models models, String promptLabel, Observation observation, Consumer<Event> journal, ReviewAnswer answer) {

    public RunContext within(Observation inner) {
        return new RunContext(models, promptLabel, inner, journal, answer);
    }

    public void log(String kind, String text, String detail) {
        journal.accept(new Event(kind, text, detail, System.currentTimeMillis() / 1000.0));
    }
}
