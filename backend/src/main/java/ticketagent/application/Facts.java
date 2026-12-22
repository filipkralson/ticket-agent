package ticketagent.application;

import static java.util.stream.Collectors.joining;

import java.util.List;
import ticketagent.application.port.PolicySearch;
import ticketagent.application.port.Shop;
import ticketagent.domain.Article;
import ticketagent.domain.Order;

/** The facts decisions are based on: the customer's orders and the rules of the shop. */
public class Facts {
    private static final int ARTICLES = 3;

    private final Shop shop;
    private final PolicySearch policies;

    public Facts(Shop shop, PolicySearch policies) {
        this.shop = shop;
        this.policies = policies;
    }

    /** Someone else's order and a missing one look the same, so the reply cannot reveal that the order exists. */
    public String order(String id, String email) {
        return shop.order(id.strip().replaceFirst("^#+", ""))
                .filter(order -> order.email().equals(email))
                .map(Order::describe)
                .orElse("This customer has no order %s.".formatted(id));
    }

    public String policies(String query) {
        return search(query).stream().map(Article::text).collect(joining("\n"));
    }

    public List<Article> search(String query) {
        return policies.search(query, ARTICLES);
    }
}
