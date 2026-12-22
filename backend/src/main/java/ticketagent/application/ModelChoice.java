package ticketagent.application;

import java.util.List;
import java.util.stream.Stream;
import ticketagent.application.RequestException.Reason;
import ticketagent.application.port.ModelCatalog;
import ticketagent.application.port.ModelCatalog.GatewayDownException;
import ticketagent.application.port.TicketRepository;
import ticketagent.domain.Models;

/** Which models process the next tickets. */
public class ModelChoice {
    private final ModelCatalog catalog;
    private final TicketRepository repository;
    private final Models defaults;
    private final List<String> decisionModels;
    private volatile Models current;

    public ModelChoice(
            ModelCatalog catalog, TicketRepository repository, Models defaults, List<String> decisionModels) {
        this.catalog = catalog;
        this.repository = repository;
        this.defaults = defaults;
        this.decisionModels = decisionModels;
        this.current = repository.models().orElse(defaults);
    }

    public Models current() {
        return current;
    }

    public Models defaults() {
        return defaults;
    }

    public List<String> decisionModels() {
        return decisionModels;
    }

    public List<String> chatModels() {
        try {
            return catalog.chatModels();
        } catch (GatewayDownException error) {
            throw new RequestException(
                    Reason.UNAVAILABLE, "The LiteLLM gateway is not responding. Check docker compose ps.");
        }
    }

    public Models choose(Models models) {
        List<String> chat = chatModels();
        List<String> unknown = Stream.concat(
                        Stream.of(models.worker(), models.judge()).filter(name -> !chat.contains(name)),
                        Stream.of(models.decision())
                                .filter(name -> !name.isEmpty() && !decisionModels.contains(name)))
                .distinct()
                .toList();
        if (!unknown.isEmpty()) {
            throw new RequestException(
                    Reason.INVALID, "The gateway does not know this model: " + String.join(", ", unknown));
        }
        repository.saveModels(models);
        current = models;
        return models;
    }
}
