package ticketagent.infrastructure.langfuse;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ticketagent.application.port.Observation;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.PromptText;
import ticketagent.application.port.Tracing;
import ticketagent.domain.Ticket;

/** Without Langfuse nothing is sent and the prompts from the application apply. */
public class LangfuseOff implements Tracing, PromptRepository {

    @Override
    public Observation ticket(Ticket ticket) {
        return Observation.NONE;
    }

    @Override
    public Observation continued(Parent parent, String name, Object input) {
        return Observation.NONE;
    }

    @Override
    public void score(String ticketId, String name, Object value, String comment) {}

    @Override
    public Optional<String> projectUrl() {
        return Optional.empty();
    }

    @Override
    public Optional<PromptText> find(String name, String label) {
        return Optional.empty();
    }

    @Override
    public void refresh(Collection<String> names, String label) {}

    @Override
    public List<String> publishMissing(Map<String, String> defaults) {
        throw new IllegalStateException("Langfuse is not configured.");
    }
}
