package ticketagent.application;

import java.util.Optional;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ticketagent.application.port.DecisionModel.UnavailableException;
import ticketagent.application.port.Shop;
import ticketagent.application.port.Workflow.Message;
import ticketagent.domain.Decision;
import ticketagent.domain.Node;
import ticketagent.domain.Progress;
import ticketagent.domain.ReviewAnswer;
import ticketagent.domain.Status;
import ticketagent.domain.Verdict;

/** What happens in each step. domain.Routing determines their order and the graph runs them. */
public class TicketSteps {
    private static final Logger log = LoggerFactory.getLogger(TicketSteps.class);

    private final Agent agent;
    private final Judges judges;
    private final Deciders deciders;
    private final Shop shop;

    public TicketSteps(Agent agent, Judges judges, Deciders deciders, Shop shop) {
        this.agent = agent;
        this.judges = judges;
        this.deciders = deciders;
        this.shop = shop;
    }

    /** Returns only what the step changed. */
    public Progress run(Node node, RunContext context, Message ticket, Progress state) {
        return switch (node) {
            case TRIAGE -> Progress.triaged(decideWith(
                    context,
                    () -> deciders.triage(context, ticket.text()),
                    () -> agent.triage(context, ticket.text())));
            case INVESTIGATE -> agent.investigate(context, ticket.email(), ticket.text());
            case DECIDE -> Progress.decided(
                    agent.decide(context, ticket.text(), state), state.decisionAttemptsSoFar() + 1);
            case JUDGE_DECISION -> Progress.decisionJudged(judgeDecision(context, ticket, state));
            case DRAFT -> Progress.drafted(
                    agent.draft(context, ticket.text(), state), state.replyAttemptsSoFar() + 1);
            case JUDGE_REPLY -> Progress.replyJudged(decideWith(
                    context,
                    () -> deciders.reply(context, ticket.text(), state.evidence(), state.decision(), state.reply()),
                    () -> judges.reply(context, ticket.text(), state.evidence(), state.decision(), state.reply())));
            case HUMAN_REVIEW -> review(context.answer(), state);
            case SEND -> Progress.closed(Status.SENT); // the helpdesk API would be called here
            case CLOSE_SPAM -> Progress.closed(Status.CLOSED_SPAM);
            case END -> throw new IllegalArgumentException("END is not a step");
        };
    }

    private Verdict judgeDecision(RunContext context, Message ticket, Progress state) {
        Decision decision = state.decision();
        Optional<String> problem = decision.problem(shop.order(decision.orderNumber()), ticket.email());
        if (problem.isPresent()) {
            return Verdict.failed(problem.get());
        }
        return decideWith(
                context,
                () -> deciders.decision(context, ticket.text(), state.evidence(), decision),
                () -> judges.decision(context, ticket.text(), state.evidence(), decision));
    }

    private static Progress review(ReviewAnswer answer, Progress state) {
        if (!answer.approved()) {
            return Progress.closed(Status.TAKEN_OVER);
        }
        String edited = answer.reply();
        return Progress.approved(edited == null || edited.isBlank() ? state.reply() : edited);
    }

    /** The decision model is optional. Without it, or when it does not answer, the LLM decides. */
    private static <T> T decideWith(RunContext context, Supplier<T> decider, Supplier<T> llm) {
        if (context.models().usesDecisionModel()) {
            try {
                return decider.get();
            } catch (UnavailableException error) {
                log.warn("The decision model did not answer, the LLM decides: {}", error.getMessage());
            }
        }
        return llm.get();
    }
}
