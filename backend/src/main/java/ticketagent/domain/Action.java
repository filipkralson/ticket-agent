package ticketagent.domain;

import java.util.Locale;

/** What we do for the customer. One definition for the agent, the judge and the decision model. */
public enum Action {
    REFUND(
            "the customer wants to return goods, cancel an order or get money back, "
                    + "and the rules DO entitle them to it",
            "promises that the customer will get money back"),
    REPLACE(
            "the customer wants a new item and the rules DO entitle them to it, "
                    + "or the rules consider the shipment lost",
            "promises a new item"),
    ESCALATE(
            "the rules say that a person or a technician takes over the case",
            "hands the case over to a colleague or a technician"),
    REPLY_ONLY(
            "the customer is only asking, or the rules do NOT entitle them to what they want; "
                    + "never when they ask for a refund or a new item and are entitled to it",
            "only informs, or declines the request, for example refuses a refund");

    public final String meaning;
    /** How the action shows in the text of the reply. */
    public final String announcedAs;

    Action(String meaning, String announcedAs) {
        this.meaning = meaning;
        this.announcedAs = announcedAs;
    }

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
