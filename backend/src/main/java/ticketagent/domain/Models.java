package ticketagent.domain;

/**
 * Which models process a ticket.
 *
 * @param decision decision model for triage and checks; empty = the worker and the judge decide
 */
public record Models(String worker, String judge, String decision) {
    public Models {
        decision = decision == null ? "" : decision;
    }

    public boolean usesDecisionModel() {
        return !decision.isBlank();
    }
}
