package ticketagent.application.port;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Storage of prompts that can change at runtime. The label determines which version applies. */
public interface PromptRepository {

    /** The last loaded version. Does not touch the network. */
    Optional<PromptText> find(String name, String label);

    /** Loads the current versions. An outage must not stop a ticket, the last known ones then apply. */
    void refresh(Collection<String> names, String label);

    /** Uploads prompts missing from the repository. Does not change existing ones. */
    List<String> publishMissing(Map<String, String> defaults);
}
