package ticketagent.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** A ticket and its history. Immutable: every change returns a new version. */
public record Ticket(
        String id,
        String email,
        String text,
        double created,
        Status status,
        Node current,
        List<Step> steps,
        ReviewRequest review,
        String reply,
        Models models,
        boolean traced,
        String error) {

    public static Ticket queued(String id, String email, String text, double now, Models models, boolean traced) {
        return new Ticket(id, email, text, now, Status.QUEUED, null, List.of(), null, null, models, traced, null);
    }

    public Ticket requeued() {
        return with(Status.QUEUED, current, steps, null, reply, error);
    }

    public Ticket running() {
        return with(Status.RUNNING, current, steps, review, reply, error);
    }

    /** After an approval the interrupted step starts again, but it stays a single step in the record. */
    public Ticket startStep(Node node, double now) {
        List<Step> all = new ArrayList<>(steps);
        if (!interrupted()) {
            all.add(Step.start(node, now));
        }
        return with(status, node, all, review, reply, error);
    }

    public Ticket finishStep(Progress changes, double now) {
        return withLastStep(step -> step.finish(changes, now));
    }

    public Ticket log(Event event) {
        return steps.isEmpty() ? this : withLastStep(step -> step.log(event));
    }

    public Ticket awaiting(ReviewRequest request) {
        return with(Status.AWAITING_APPROVAL, Node.HUMAN_REVIEW, steps, request, reply, error);
    }

    public Ticket closed(Progress state) {
        String sent = state.status() == Status.SENT ? state.reply() : reply;
        return with(state.status(), null, steps, null, sent, error);
    }

    public Ticket failed(String message) {
        return with(Status.FAILED, current, steps, review, reply, message);
    }

    /** The last step did not finish: it waits for a human, or a restart interrupted it. */
    public boolean interrupted() {
        return !steps.isEmpty() && steps.getLast().running();
    }

    public boolean unfinished() {
        return status == Status.QUEUED || status == Status.RUNNING;
    }

    public boolean seenByHuman() {
        return steps.stream().anyMatch(step -> step.node() == Node.HUMAN_REVIEW);
    }

    /** Matches the beginning of the ID, or a part of the e-mail or the text. */
    public boolean matches(String query) {
        String wanted = query.strip().toLowerCase(Locale.ROOT);
        return id.startsWith(wanted)
                || email.toLowerCase(Locale.ROOT).contains(wanted)
                || text.toLowerCase(Locale.ROOT).contains(wanted);
    }

    /** The latest known value, or null. */
    <T> T last(Function<Progress, T> value) {
        for (Step step : steps.reversed()) {
            T found = value.apply(step.data());
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private Ticket withLastStep(UnaryOperator<Step> change) {
        List<Step> all = new ArrayList<>(steps);
        all.set(all.size() - 1, change.apply(all.getLast()));
        return with(status, current, all, review, reply, error);
    }

    private Ticket with(
            Status status, Node current, List<Step> steps, ReviewRequest review, String reply, String error) {
        return new Ticket(id, email, text, created, status, current, List.copyOf(steps), review, reply, models, traced,
                error);
    }
}
