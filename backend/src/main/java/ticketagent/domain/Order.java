package ticketagent.domain;

/** Age is in days so that evaluations do not depend on today's date. */
public record Order(
        String id,
        String email,
        String product,
        int totalEur,
        String status,
        Integer daysSinceDelivery,
        Integer daysSinceShipping) {

    public String describe() {
        String text = "Order %s: %s, price €%d, status: %s".formatted(id, product, totalEur, status);
        if (daysSinceDelivery != null) {
            text += ", delivered " + daysSinceDelivery + " days ago";
        }
        if (daysSinceShipping != null) {
            text += ", shipped " + daysSinceShipping + " days ago";
        }
        return text + ".";
    }
}
