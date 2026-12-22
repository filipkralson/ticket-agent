package ticketagent.domain;

import java.util.Locale;

public enum Status {
    QUEUED, RUNNING, AWAITING_APPROVAL, SENT, CLOSED_SPAM, TAKEN_OVER, FAILED;

    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
