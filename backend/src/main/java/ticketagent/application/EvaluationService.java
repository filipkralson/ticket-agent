package ticketagent.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import ticketagent.application.port.Observation;
import ticketagent.application.port.Shop;
import ticketagent.application.port.Tracing;
import ticketagent.application.port.Workflow;
import ticketagent.application.port.Workflow.Message;
import ticketagent.domain.Article;
import ticketagent.domain.Decision;
import ticketagent.domain.Models;
import ticketagent.domain.Node;
import ticketagent.domain.Progress;
import ticketagent.domain.Triage;
import ticketagent.domain.Verdict;

/**
 * Single steps for evaluations. Nothing is stored and no LLM stands in for the decision model here:
 * the decision model itself is being measured.
 */
public class EvaluationService {

    /** @param parent where the run belongs in the trace of the experiment, or null */
    public record Setup(Models models, String promptLabel, Tracing.Parent parent) {}

    /** The case to judge. For a decision check the reply is null. */
    public record JudgeCase(
            String email, String text, String order, List<String> articles, Decision decision, String reply) {}

    private final Agent agent;
    private final Judges judges;
    private final Deciders deciders;
    private final Facts facts;
    private final Shop shop;
    private final Prompts prompts;
    private final Tracing tracing;
    private final Supplier<Workflow> workflows;

    /** @param workflows supplies a new graph every time, which keeps its state in memory only */
    public EvaluationService(
            Agent agent,
            Judges judges,
            Deciders deciders,
            Facts facts,
            Shop shop,
            Prompts prompts,
            Tracing tracing,
            Supplier<Workflow> workflows) {
        this.agent = agent;
        this.judges = judges;
        this.deciders = deciders;
        this.facts = facts;
        this.shop = shop;
        this.prompts = prompts;
        this.tracing = tracing;
        this.workflows = workflows;
    }

    public Triage triage(Setup setup, String text) {
        return traced(setup, "triage", text, context ->
                setup.models().usesDecisionModel() ? deciders.triage(context, text) : agent.triage(context, text));
    }

    public List<Article> retrieval(Setup setup, String query) {
        return traced(setup, "retrieval", query, context -> facts.search(query));
    }

    public Verdict judgeDecision(Setup setup, JudgeCase given) {
        return traced(setup, "judge_decision", given, context -> setup.models().usesDecisionModel()
                ? deciders.decision(context, given.text(), evidence(given), decision(given))
                : judges.decision(context, given.text(), evidence(given), decision(given)));
    }

    public Verdict judgeReply(Setup setup, JudgeCase given) {
        return traced(setup, "judge_reply", given, context -> setup.models().usesDecisionModel()
                ? deciders.reply(context, given.text(), evidence(given), decision(given), given.reply())
                : judges.reply(context, given.text(), evidence(given), decision(given), given.reply()));
    }

    public Workflow.Result workflow(Setup setup, Message message) {
        Workflow.Listener silent = new Workflow.Listener() {
            @Override
            public void started(Node node) {}

            @Override
            public void finished(Node node, Progress changes) {}
        };
        return traced(setup, "workflow", message, context ->
                workflows.get().run(UUID.randomUUID().toString(), message, context, silent));
    }

    private <T> T traced(Setup setup, String name, Object input, Function<RunContext, T> run) {
        prompts.refresh(setup.promptLabel());
        try (Observation trace = tracing.continued(setup.parent(), name, input)) {
            try {
                T output = run.apply(
                        new RunContext(setup.models(), setup.promptLabel(), trace, event -> {}, null));
                trace.output(output);
                return output;
            } catch (RuntimeException error) {
                trace.failed(error.getMessage());
                throw error;
            }
        }
    }

    private String evidence(JudgeCase given) {
        List<String> lines = new ArrayList<>();
        if (given.order() != null) {
            lines.add(facts.order(given.order(), given.email()));
        }
        for (String id : given.articles()) {
            lines.add(shop.articles().stream()
                    .filter(article -> article.id().equals(id))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown rule " + id))
                    .text());
        }
        return String.join("\n", lines);
    }

    private static Decision decision(JudgeCase given) {
        Decision decision = given.decision();
        return new Decision(decision.reason(), decision.action(), given.order(), decision.refundEur());
    }
}
