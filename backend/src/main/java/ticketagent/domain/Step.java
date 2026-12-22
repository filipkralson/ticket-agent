package ticketagent.domain;

import java.util.ArrayList;
import java.util.List;

/** @param seconds null while the step is running or waiting for a human */
public record Step(Node node, double started, Double seconds, Progress data, List<Event> events) {

    static Step start(Node node, double now) {
        return new Step(node, now, null, Progress.NONE, List.of());
    }

    boolean running() {
        return seconds == null;
    }

    Step finish(Progress changes, double now) {
        return new Step(node, started, Math.round((now - started) * 10) / 10.0, changes, events);
    }

    Step log(Event event) {
        List<Event> all = new ArrayList<>(events);
        all.add(event);
        return new Step(node, started, seconds, data, List.copyOf(all));
    }
}
