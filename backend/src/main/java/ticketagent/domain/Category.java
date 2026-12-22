package ticketagent.domain;

import java.util.Locale;

/** The agent and the decision model read the same meaning, so both sort tickets by the same rules. */
public enum Category {
    ORDER("order status, shipping, non-delivery or cancellation"),
    RETURN("the customer wants to return working goods because they do not want them"),
    DEFECT("the goods are faulty, broken or stopped working"),
    QUESTION("general question (invoice, payment, store, rules)"),
    LEGAL_THREAT("the customer threatens with a court, a lawyer or a complaint to a consumer protection authority"),
    SPAM("advertising, fraud or an offer of services unrelated to a purchase");

    public static final String LEGAL_RULE = "If the customer threatens legal action, it is always legal_threat, "
            + "even if they also report a defect or return something.";

    public final String meaning;

    Category(String meaning) {
        this.meaning = meaning;
    }

    /** This form is used in the data and in the prompts. */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
