package ticketagent.application;

import java.util.List;
import java.util.stream.Collectors;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.LanguageModel.Request;
import ticketagent.application.port.LanguageModel.Tool;
import ticketagent.application.port.LanguageModel.ToolOutput;
import ticketagent.application.port.PromptText;
import ticketagent.domain.Decision;
import ticketagent.domain.Progress;
import ticketagent.domain.Triage;

/** The steps done by the worker model: triage, fact finding, decision and reply. */
public class Agent {
    private static final int MAX_MODEL_CALLS = 5;

    private final LanguageModel model;
    private final Prompts prompts;
    private final Facts facts;

    public Agent(LanguageModel model, Prompts prompts, Facts facts) {
        this.model = model;
        this.prompts = prompts;
        this.facts = facts;
    }

    public Triage triage(RunContext context, String text) {
        return model.structured(context, request(context, prompt(context, "triage"), text), Triage.class);
    }

    Progress investigate(RunContext context, String email, String text) {
        List<Tool> tools = List.of(
                // The e-mail comes from the helpdesk. The model does not see it, so it cannot forge it.
                new Tool(
                        "get_order",
                        "Looks up the status, price and age of an order by its number, e.g. 1001.",
                        "order_id",
                        id -> facts.order(id, email)),
                new Tool(
                        "search_policies",
                        "Searches the rules of the shop: returns, defects, shipping, cancellation, invoices, payments, "
                                + "store.",
                        "query",
                        facts::policies));
        List<ToolOutput> outputs = model.useTools(
                context, request(context, prompt(context, "investigate"), text), tools, MAX_MODEL_CALLS);
        String evidence = outputs.stream()
                .flatMap(output -> output.content().lines())
                .distinct()
                .collect(Collectors.joining("\n"));
        return Progress.investigated(
                evidence.isEmpty() ? "No facts could be found." : evidence,
                outputs.stream().map(ToolOutput::tool).toList());
    }

    Decision decide(RunContext context, String text, Progress state) {
        PromptText system = prompt(context, "decide");
        String user = Sections.of("TICKET", text, "FACTS", state.evidence());
        if (state.decisionVerdict() != null) {
            system = system.append(prompt(context, "decide-retry"));
            user += "\n\n" + Sections.of(
                    "PREVIOUS DECISION", state.decision().describe(),
                    "CHECK CRITIQUE", state.decisionVerdict().critique());
        }
        return model.structured(context, request(context, system, user), Decision.class);
    }

    String draft(RunContext context, String text, Progress state) {
        String user = Sections.of(
                "TICKET", text, "FACTS", state.evidence(), "DECISION", state.decision().describe());
        if (state.replyVerdict() != null) {
            user += "\n\n" + Sections.of(
                    "PREVIOUS REPLY", state.reply(), "CHECK CRITIQUE", state.replyVerdict().critique());
        }
        return model.text(context, request(context, prompt(context, "draft"), user)).strip();
    }

    private PromptText prompt(RunContext context, String name) {
        return prompts.load(name, context.promptLabel());
    }

    private static Request request(RunContext context, PromptText system, String user) {
        return new Request(context.models().worker(), system, user);
    }
}
