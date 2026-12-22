package ticketagent.domain;

import java.util.Objects;
import java.util.Optional;

/** @param orderId the order number as the model wrote it, or null */
public record Decision(String reason, Action action, String orderId, int refundEur) {
    public Decision {
        Objects.requireNonNull(reason, "missing reason");
        Objects.requireNonNull(action, "missing action");
    }

    public String orderNumber() {
        return orderId == null ? "" : orderId.replaceAll("\\D", "");
    }

    /** What code can verify is not left to an LLM. Returns a description of the problem. */
    public Optional<String> problem(Optional<Order> order, String email) {
        if (action != Action.REFUND && action != Action.REPLACE) {
            return Optional.empty();
        }
        if (order.isEmpty() || !order.get().email().equals(email)) {
            return Optional.of("A refund or a replacement needs an existing order of this customer.");
        }
        int total = order.get().totalEur();
        return action == Action.REFUND && refundEur != total
                ? Optional.of("The refund must be exactly €%d.".formatted(total))
                : Optional.empty();
    }

    public String describe() {
        String refund = action == Action.REFUND ? ", amount €" + refundEur : "";
        return "action: " + action + refund + "\nreason: " + reason;
    }
}
