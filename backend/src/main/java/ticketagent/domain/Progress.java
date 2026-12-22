package ticketagent.domain;

import java.util.List;

/** What the workflow knows so far. The same type describes what one step added; what it did not change is null. */
public record Progress(
        Triage triage,
        String evidence,
        List<String> toolsUsed,
        Decision decision,
        Verdict decisionVerdict,
        Integer decisionAttempts,
        String reply,
        Verdict replyVerdict,
        Integer replyAttempts,
        Status status) {

    public static final Progress NONE = new Progress(null, null, null, null, null, null, null, null, null, null);

    public static Progress triaged(Triage triage) {
        return new Progress(triage, null, null, null, null, null, null, null, null, null);
    }

    public static Progress investigated(String evidence, List<String> toolsUsed) {
        return new Progress(null, evidence, toolsUsed, null, null, null, null, null, null, null);
    }

    public static Progress decided(Decision decision, int attempts) {
        return new Progress(null, null, null, decision, null, attempts, null, null, null, null);
    }

    public static Progress decisionJudged(Verdict verdict) {
        return new Progress(null, null, null, null, verdict, null, null, null, null, null);
    }

    public static Progress drafted(String reply, int attempts) {
        return new Progress(null, null, null, null, null, null, reply, null, attempts, null);
    }

    public static Progress replyJudged(Verdict verdict) {
        return new Progress(null, null, null, null, null, null, null, verdict, null, null);
    }

    public static Progress approved(String reply) {
        return new Progress(null, null, null, null, null, null, reply, null, null, null);
    }

    public static Progress closed(Status status) {
        return new Progress(null, null, null, null, null, null, null, null, null, status);
    }

    public int decisionAttemptsSoFar() {
        return decisionAttempts == null ? 0 : decisionAttempts;
    }

    public int replyAttemptsSoFar() {
        return replyAttempts == null ? 0 : replyAttempts;
    }
}
