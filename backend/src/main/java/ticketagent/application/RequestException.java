package ticketagent.application;

/** The request cannot be fulfilled. The message is meant for the user. */
public class RequestException extends RuntimeException {

    public enum Reason { INVALID, NOT_FOUND, CONFLICT, UNAVAILABLE }

    private final Reason reason;

    public RequestException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
