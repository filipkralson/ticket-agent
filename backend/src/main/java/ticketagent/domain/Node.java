package ticketagent.domain;

import java.util.Locale;

/** Workflow steps. {@link Routing} determines their order. */
public enum Node {
    TRIAGE, INVESTIGATE, DECIDE, JUDGE_DECISION, DRAFT, JUDGE_REPLY, HUMAN_REVIEW, SEND, CLOSE_SPAM, END;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
