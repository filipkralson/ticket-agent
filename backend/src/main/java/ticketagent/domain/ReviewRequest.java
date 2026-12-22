package ticketagent.domain;

/** What the human has to decide. The decision and the draft may be missing. */
public record ReviewRequest(String why, String decision, String reply) {

    public static ReviewRequest of(Progress state) {
        return new ReviewRequest(
                Routing.reviewReason(state).orElse(""),
                state.decision() == null ? null : state.decision().describe(),
                state.reply());
    }
}
