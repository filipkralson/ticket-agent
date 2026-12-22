package ticketagent.domain;

/** A row of the list. For a waiting ticket also what the human has to decide and since when it waits. */
public record Summary(
        String id,
        String email,
        String text,
        double created,
        Status status,
        Node current,
        Category category,
        Action action,
        Integer refundEur,
        Double waitingSince) {

    public static Summary of(Ticket ticket) {
        Triage triage = ticket.last(Progress::triage);
        Decision decision = ticket.last(Progress::decision);
        boolean waiting = ticket.status() == Status.AWAITING_APPROVAL && !ticket.steps().isEmpty();
        return new Summary(
                ticket.id(),
                ticket.email(),
                ticket.text(),
                ticket.created(),
                ticket.status(),
                ticket.current(),
                triage == null ? null : triage.category(),
                decision == null ? null : decision.action(),
                decision == null ? null : decision.refundEur(),
                waiting ? ticket.steps().getLast().started() : null);
    }
}
