package ticketagent.web;

import ticketagent.application.RequestException;
import ticketagent.application.RequestException.Reason;

final class Limits {
    private Limits() {}

    static void check(String text, int max) {
        if (text != null && text.length() > max) {
            throw new RequestException(Reason.INVALID, "The text can have at most " + max + " characters.");
        }
    }
}
