package ticketagent.web;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ticketagent.application.ModelChoice;
import ticketagent.application.TicketService;
import ticketagent.application.port.Tracing;
import ticketagent.domain.Models;
import ticketagent.domain.Overview;
import ticketagent.domain.ReviewAnswer;
import ticketagent.domain.Summary;
import ticketagent.domain.Ticket;

/** The operator interface. The proxy handles the login (Caddyfile). */
@RestController
@RequestMapping("/api/operator")
class OperatorController {
    private static final int MAX_REPLY = 4000;

    record Desk(Models models, String langfuseUrl, double now, List<Summary> tickets, List<Summary> waiting) {}

    record Stats(String langfuseUrl, @JsonUnwrapped Overview overview) {}

    record Review(boolean approved, String reply) {}

    record Available(List<String> chat, List<String> decision) {}

    private final TicketService tickets;
    private final ModelChoice models;
    private final Tracing tracing;

    OperatorController(TicketService tickets, ModelChoice models, Tracing tracing) {
        this.tickets = tickets;
        this.models = models;
        this.tracing = tracing;
    }

    @GetMapping("/tickets")
    Desk desk(@RequestParam(defaultValue = "") String q) {
        return new Desk(
                models.current(),
                tracing.projectUrl().orElse(null),
                System.currentTimeMillis() / 1000.0,
                tickets.search(q),
                tickets.waiting());
    }

    @GetMapping("/stats")
    Stats stats() {
        return new Stats(tracing.projectUrl().orElse(null), tickets.overview());
    }

    @GetMapping("/tickets/{id}")
    Ticket detail(@PathVariable String id) {
        return tickets.find(id);
    }

    @PostMapping("/tickets/{id}/review")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String, Boolean> review(@PathVariable String id, @RequestBody Review review) {
        Limits.check(review.reply(), MAX_REPLY);
        String reply = review.reply() == null ? "" : review.reply().strip();
        tickets.review(id, new ReviewAnswer(review.approved(), reply));
        return Map.of("ok", true);
    }

    @GetMapping("/models")
    Available available() {
        return new Available(models.chatModels(), models.decisionModels());
    }

    @PutMapping("/models")
    Models choose(@RequestBody Models choice) {
        return models.choose(choice);
    }
}
