package ticketagent.application.port;

import java.util.List;
import java.util.Optional;
import ticketagent.domain.Models;
import ticketagent.domain.Ticket;

/** Permanent storage of tickets and the chosen models. */
public interface TicketRepository {
    void save(Ticket ticket);

    List<Ticket> all();

    void saveModels(Models models);

    Optional<Models> models();
}
