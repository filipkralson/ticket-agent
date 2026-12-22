package ticketagent.infrastructure.ai;

import java.util.List;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import ticketagent.application.port.ModelCatalog;

public class LiteLlmCatalog implements ModelCatalog {

    private record Listing(List<Model> data) {}

    private record Model(String id) {}

    private final RestClient gateway;

    public LiteLlmCatalog(RestClient gateway) {
        this.gateway = gateway;
    }

    @Override
    public List<String> chatModels() {
        try {
            Listing listing = gateway.get().uri("/v1/models").retrieve().body(Listing.class);
            return listing.data().stream().map(Model::id).sorted().toList();
        } catch (RestClientException error) {
            throw new GatewayDownException(error);
        }
    }
}
