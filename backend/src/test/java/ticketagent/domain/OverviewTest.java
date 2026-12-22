package ticketagent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static ticketagent.domain.Node.DECIDE;
import static ticketagent.domain.Node.HUMAN_REVIEW;
import static ticketagent.domain.Node.JUDGE_DECISION;
import static ticketagent.domain.Node.JUDGE_REPLY;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OverviewTest {
    private static final Progress PASSED = Progress.decisionJudged(new Verdict(true, "", Map.of()));
    private static final Progress FAILED = Progress.decisionJudged(Verdict.failed(""));

    private static Step step(Node node, Double seconds, Progress data) {
        return new Step(node, 5, seconds, data, List.of());
    }

    private static Ticket ticket(Status status, Step... steps) {
        return new Ticket("a", "e", "t", 1, status, null, List.of(steps), null, null, null, false, null);
    }

    @Test
    void countsOutcomesChecksAndTimesWithoutWaitingForHuman() {
        Overview overview = Overview.of(List.of(
                ticket(Status.SENT, step(DECIDE, 2.0, Progress.NONE), step(JUDGE_DECISION, 1.0, PASSED)),
                ticket(Status.SENT,
                        step(JUDGE_DECISION, 1.0, FAILED),
                        step(JUDGE_DECISION, 3.0, PASSED),
                        step(HUMAN_REVIEW, 900.0, Progress.NONE)),
                ticket(Status.TAKEN_OVER,
                        step(JUDGE_DECISION, 1.0, FAILED), step(JUDGE_DECISION, 1.0, FAILED)),
                ticket(Status.FAILED, step(DECIDE, null, Progress.NONE)),
                ticket(Status.RUNNING, step(JUDGE_DECISION, 1.0, PASSED))));
        assertThat(overview.tickets()).extracting(closed -> closed.outcome().toString())
                .containsExactly("automatic", "approved", "taken_over", "failed");
        assertThat(overview.checks()).isEqualTo(Map.of(
                JUDGE_DECISION, new Overview.Checks(1, 1, 1), JUDGE_REPLY, new Overview.Checks(0, 0, 0)));
        assertThat(overview.medianTotal()).isEqualTo(3);
        assertThat(overview.medianSeconds()).isEqualTo(Map.of(DECIDE, 2.0, JUDGE_DECISION, 1.0));
        assertThat(Overview.of(List.of()).medianTotal()).isNull();
    }
}
