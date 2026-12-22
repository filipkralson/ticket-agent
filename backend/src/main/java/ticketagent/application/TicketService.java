package ticketagent.application;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ticketagent.application.RequestException.Reason;
import ticketagent.application.port.Observation;
import ticketagent.application.port.Shop;
import ticketagent.application.port.TicketRepository;
import ticketagent.application.port.Tracing;
import ticketagent.application.port.Workflow;
import ticketagent.domain.Event;
import ticketagent.domain.Models;
import ticketagent.domain.Node;
import ticketagent.domain.Overview;
import ticketagent.domain.Progress;
import ticketagent.domain.ReviewAnswer;
import ticketagent.domain.Status;
import ticketagent.domain.Summary;
import ticketagent.domain.Ticket;
import ticketagent.domain.Verdict;

/** Accepts tickets, runs them in the background and records the progress shown on the web. */
public class TicketService {
    private static final int LIST_LIMIT = 100; // search finds older tickets
    private static final Logger log = LoggerFactory.getLogger(TicketService.class);

    private final Workflow workflow;
    private final TicketRepository repository;
    private final Tracing tracing;
    private final Prompts prompts;
    private final ModelChoice models;
    private final Shop shop;
    private final Executor worker;
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();

    /** @param worker must run tasks one at a time: a single GPU cannot fit more tickets at once */
    public TicketService(
            Workflow workflow,
            TicketRepository repository,
            Tracing tracing,
            Prompts prompts,
            ModelChoice models,
            Shop shop,
            Executor worker) {
        this.workflow = workflow;
        this.repository = repository;
        this.tracing = tracing;
        this.prompts = prompts;
        this.models = models;
        this.shop = shop;
        this.worker = worker;
        repository.all().forEach(ticket -> tickets.put(ticket.id(), ticket));
    }

    /** Finishes tickets interrupted by a restart. */
    public void resumeUnfinished() {
        tickets.values().stream()
                .filter(Ticket::unfinished)
                .sorted(Comparator.comparingDouble(Ticket::created))
                .forEach(ticket -> worker.execute(() -> {
                    log.info("{} continues after a restart", shortId(ticket.id()));
                    if (ticket.interrupted()) {
                        journal(ticket.id(), new Event(
                                "restart", "The server restarted, repeating the step", null, now()));
                    }
                    advance(ticket.id(), null);
                }));
    }

    public Ticket submit(String email, String text) {
        String message = text == null ? "" : text.strip();
        if (message.isEmpty()) {
            throw new RequestException(Reason.INVALID, "Write a message.");
        }
        if (shop.orders().stream().noneMatch(order -> order.email().equals(email))) {
            throw new RequestException(Reason.INVALID, "Unknown demo account.");
        }
        String id = UUID.randomUUID().toString().replace("-", "");
        // A change of models applies only to later tickets.
        Ticket ticket = Ticket.queued(
                id, email, message, now(), models.current(), tracing.projectUrl().isPresent());
        tickets.put(id, ticket);
        repository.save(ticket);
        worker.execute(() -> advance(id, null));
        return ticket;
    }

    public void review(String id, ReviewAnswer answer) {
        if (answer.approved() && answer.reply().isBlank()) {
            throw new RequestException(Reason.INVALID, "The reply must not be empty.");
        }
        find(id);
        update(id, ticket -> { // atomic: a double click must not run the graph twice
            if (ticket.status() != Status.AWAITING_APPROVAL) {
                throw new RequestException(Reason.CONFLICT, "The ticket is no longer waiting for approval.");
            }
            return ticket.requeued();
        });
        save(id);
        tracing.score(id, "approved_by_human", answer.approved(), null);
        worker.execute(() -> advance(id, answer));
    }

    public Ticket find(String id) {
        Ticket ticket = tickets.get(id);
        if (ticket == null) {
            throw new RequestException(Reason.NOT_FOUND, "There is no ticket with this number.");
        }
        return ticket;
    }

    /** Newest first. */
    public List<Summary> search(String query) {
        return newest(query).stream().map(Summary::of).toList();
    }

    /** Separate, so that neither search nor the list limit hides them. The first one has waited longest. */
    public List<Summary> waiting() {
        return tickets.values().stream()
                .filter(ticket -> ticket.status() == Status.AWAITING_APPROVAL)
                .map(Summary::of)
                .sorted(Comparator.comparingDouble(Summary::waitingSince))
                .toList();
    }

    public Overview overview() {
        return Overview.of(newest(""));
    }

    private List<Ticket> newest(String query) {
        return tickets.values().stream()
                .filter(ticket -> ticket.matches(query))
                .sorted(Comparator.comparingDouble(Ticket::created).reversed())
                .limit(LIST_LIMIT)
                .toList();
    }

    private void advance(String id, ReviewAnswer answer) {
        Ticket ticket = update(id, Ticket::running);
        try (Observation trace = tracing.ticket(ticket)) {
            try {
                prompts.refresh(Prompts.PRODUCTION);
                RunContext context = new RunContext(
                        usable(ticket.models()), Prompts.PRODUCTION, trace, event -> journal(id, event), answer);
                Workflow.Result result = workflow.run(
                        id, new Workflow.Message(ticket.email(), ticket.text()), context, listener(id));
                ticket = update(id, t -> result.review() != null
                        ? t.awaiting(result.review())
                        : t.closed(result.state()));
            } catch (Exception error) { // thread boundary: otherwise the ticket would “run” forever
                log.error("Ticket {} failed", id, error);
                String message = error.getClass().getSimpleName() + ": " + error.getMessage();
                ticket = update(id, t -> t.failed(message));
                trace.failed(message);
            }
            trace.output(ticket.reply() != null ? ticket.reply() : ticket.status());
        }
        save(id);
        if (ticket.status() != Status.AWAITING_APPROVAL) {
            tracing.score(id, "outcome", ticket.status().toString(), null);
            tracing.score(id, "without_human", !ticket.seenByHuman(), null);
        }
    }

    private Workflow.Listener listener(String id) {
        return new Workflow.Listener() {
            @Override
            public void started(Node node) {
                update(id, ticket -> ticket.startStep(node, now()));
                save(id);
            }

            @Override
            public void finished(Node node, Progress changes) {
                update(id, ticket -> ticket.finishStep(changes, now()));
                save(id);
                score("decision_check", changes.decisionVerdict());
                score("reply_check", changes.replyVerdict());
            }

            private void score(String name, Verdict verdict) {
                if (verdict != null) {
                    tracing.score(id, name, verdict.passed(), verdict.critique());
                }
            }
        };
    }

    private void journal(String id, Event event) {
        Ticket ticket = update(id, t -> t.log(event));
        log.info("{} {}: {}", shortId(id), ticket.current(), event.text());
    }

    private Ticket update(String id, UnaryOperator<Ticket> change) {
        return tickets.computeIfPresent(id, (key, ticket) -> change.apply(ticket));
    }

    private void save(String id) {
        repository.save(tickets.get(id));
    }

    /** Very old records have no models. */
    private Models usable(Models chosen) {
        return chosen == null || chosen.worker() == null ? models.defaults() : chosen;
    }

    private static String shortId(String id) {
        return id.substring(0, Math.min(8, id.length()));
    }

    private static double now() {
        return System.currentTimeMillis() / 1000.0;
    }
}
