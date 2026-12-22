package ticketagent.domain;

import java.util.Optional;

/** Where a ticket goes next and when a human has to see it. */
public final class Routing {
    public static final int MAX_ATTEMPTS = 2;

    private Routing() {}

    public static Node afterTriage(Progress state) {
        return switch (state.triage().category()) {
            case SPAM -> Node.CLOSE_SPAM;
            case LEGAL_THREAT -> Node.HUMAN_REVIEW;
            default -> Node.INVESTIGATE;
        };
    }

    public static Node afterDecisionJudge(Progress state) {
        if (state.decisionVerdict().passed()) {
            return Node.DRAFT;
        }
        return state.decisionAttemptsSoFar() < MAX_ATTEMPTS ? Node.DECIDE : Node.HUMAN_REVIEW;
    }

    public static Node afterReplyJudge(Progress state) {
        if (!state.replyVerdict().passed() && state.replyAttemptsSoFar() < MAX_ATTEMPTS) {
            return Node.DRAFT;
        }
        return reviewReason(state).isPresent() ? Node.HUMAN_REVIEW : Node.SEND;
    }

    public static Node afterHuman(Progress state) {
        return state.status() == Status.TAKEN_OVER ? Node.END : Node.SEND;
    }

    /** Empty means the reply can be sent automatically. */
    public static Optional<String> reviewReason(Progress state) {
        if (state.triage().category() == Category.LEGAL_THREAT) {
            return Optional.of("legal threat");
        }
        if (!state.decisionVerdict().passed()) {
            return Optional.of("the decision failed the check: " + state.decisionVerdict().critique());
        }
        if (!state.replyVerdict().passed()) {
            return Optional.of("the reply failed the check: " + state.replyVerdict().critique());
        }
        if (state.decision().action() != Action.REPLY_ONLY) {
            return Optional.of("the action “%s” requires approval".formatted(state.decision().action()));
        }
        return Optional.empty();
    }
}
