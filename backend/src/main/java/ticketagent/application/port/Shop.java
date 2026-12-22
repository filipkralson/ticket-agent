package ticketagent.application.port;

import java.util.List;
import java.util.Optional;
import ticketagent.domain.Article;
import ticketagent.domain.Order;

/** Data of the online shop. */
public interface Shop {

    /** A prepared ticket for the web demo. */
    record Example(String label, String email, String text) {}

    List<Order> orders();

    List<Article> articles();

    List<Example> examples();

    default Optional<Order> order(String id) {
        return orders().stream().filter(order -> order.id().equals(id)).findFirst();
    }
}
