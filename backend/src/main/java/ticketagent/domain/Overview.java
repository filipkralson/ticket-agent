package ticketagent.domain;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Summary of closed tickets. Computed from the records, nothing else is stored. */
public record Overview(
        List<Closed> tickets, Map<Node, Checks> checks, Map<Node, Double> medianSeconds, Double medianTotal) {

    /** Steps done by the machine. Waiting for a human does not count towards the times. */
    private static final Set<Node> WORK =
            Set.of(Node.TRIAGE, Node.INVESTIGATE, Node.DECIDE, Node.JUDGE_DECISION, Node.DRAFT, Node.JUDGE_REPLY);

    public record Closed(String id, String text, double created, Outcome outcome) {}

    public record Checks(int firstTry, int afterRetry, int failed) {}

    public enum Outcome {
        AUTOMATIC, APPROVED, TAKEN_OVER, SPAM, FAILED;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static Overview of(List<Ticket> all) {
        List<Ticket> done = all.stream().filter(ticket -> outcome(ticket) != null).toList();

        Map<Node, List<Double>> seconds = new EnumMap<>(Node.class);
        List<Double> totals = new ArrayList<>();
        for (Ticket ticket : done) {
            double total = 0;
            for (Step step : ticket.steps()) {
                if (WORK.contains(step.node()) && !step.running()) {
                    seconds.computeIfAbsent(step.node(), node -> new ArrayList<>()).add(step.seconds());
                    total += step.seconds();
                }
            }
            if (ticket.status() != Status.FAILED) {
                totals.add(total);
            }
        }
        Map<Node, Double> medians = new EnumMap<>(Node.class);
        seconds.forEach((node, values) -> medians.put(node, median(values)));

        Map<Node, Checks> checks = new EnumMap<>(Node.class);
        checks.put(Node.JUDGE_DECISION, count(done, Progress::decisionVerdict));
        checks.put(Node.JUDGE_REPLY, count(done, Progress::replyVerdict));
        return new Overview(
                done.stream().map(t -> new Closed(t.id(), t.text(), t.created(), outcome(t))).toList(),
                checks,
                medians,
                totals.isEmpty() ? null : median(totals));
    }

    /** Null means the ticket is still in progress. */
    private static Outcome outcome(Ticket ticket) {
        return switch (ticket.status()) {
            case SENT -> ticket.seenByHuman() ? Outcome.APPROVED : Outcome.AUTOMATIC;
            case CLOSED_SPAM -> Outcome.SPAM;
            case TAKEN_OVER -> Outcome.TAKEN_OVER;
            case FAILED -> Outcome.FAILED;
            default -> null;
        };
    }

    private static Checks count(List<Ticket> done, Function<Progress, Verdict> check) {
        int first = 0;
        int repaired = 0;
        int failed = 0;
        for (Ticket ticket : done) {
            List<Verdict> verdicts =
                    ticket.steps().stream().map(Step::data).map(check).filter(Objects::nonNull).toList();
            if (verdicts.isEmpty()) {
                continue;
            }
            if (verdicts.getFirst().passed()) {
                first++;
            } else if (verdicts.getLast().passed()) {
                repaired++;
            } else {
                failed++;
            }
        }
        return new Checks(first, repaired, failed);
    }

    private static double median(List<Double> values) {
        List<Double> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        double median = sorted.size() % 2 == 1
                ? sorted.get(middle)
                : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
        return Math.round(median * 10) / 10.0;
    }
}
