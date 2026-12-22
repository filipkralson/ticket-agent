package ticketagent.infrastructure.shop;

import java.util.List;
import ticketagent.application.port.Shop;
import ticketagent.domain.Article;
import ticketagent.domain.Order;
import ticketagent.infrastructure.Json;

/** A fictional online shop from resources/shop.json. */
public class DemoShop implements Shop {

    private record Data(List<Order> orders, List<Article> articles, List<Example> examples) {}

    private final Data data = Json.MAPPER.readValue(DemoShop.class.getResourceAsStream("/shop.json"), Data.class);

    @Override
    public List<Order> orders() {
        return data.orders();
    }

    @Override
    public List<Article> articles() {
        return data.articles();
    }

    @Override
    public List<Example> examples() {
        return data.examples();
    }
}
