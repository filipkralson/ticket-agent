package ticketagent.application;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.LanguageModel.Request;
import ticketagent.application.port.LanguageModel.UnreadableAnswerException;
import ticketagent.domain.Action;
import ticketagent.domain.Decision;
import ticketagent.domain.Verdict;

/**
 * LLM judge for two workflow steps: the decision and the text of the reply.
 *
 * <p>Returns pass/fail, not a 1-10 grade: a small model is more reliable at it and the result can be compared
 * directly with manual labels (see evals/). The schemas in resources/schemas describe the shape of the answers.
 */
public class Judges {

    record IndependentDecision(String rule, String comparison, String entitlement, Action correctAction) {
        IndependentDecision {
            Objects.requireNonNull(correctAction, "missing correct_action");
        }
    }

    /**
     * The judge only describes and code builds the verdict. Asked “is the reply good?”, it found fault even with
     * correct ones.
     */
    record ReplyVerdict(List<Claim> claims, Action announcedAction, YesNo answersQuestion) {
        ReplyVerdict {
            Objects.requireNonNull(claims, "missing claims");
            Objects.requireNonNull(announcedAction, "missing announced_action");
            Objects.requireNonNull(answersQuestion, "missing answers_question");
        }
    }

    record Claim(String claim, Support support) {
        Claim {
            Objects.requireNonNull(support, "missing support");
        }
    }

    enum Support {
        SUPPORTED, CONTRADICTED, NOT_STATED;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    enum YesNo {
        YES, NO;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final LanguageModel model;
    private final Prompts prompts;

    public Judges(LanguageModel model, Prompts prompts) {
        this.model = model;
        this.prompts = prompts;
    }

    /**
     * The judge decides blindly and code compares the results. When it could see the decision, it rationalised it
     * and approved everything.
     */
    public Verdict decision(RunContext context, String ticket, String facts, Decision decision) {
        String user = Sections.of("TICKET", ticket, "FACTS", facts);
        return ask(context, "judge-decision", user, IndependentDecision.class, answer -> {
            boolean agrees = answer.correctAction() == decision.action();
            String critique = "%s %s %s Correct action: “%s”."
                    .formatted(answer.rule(), answer.comparison(), answer.entitlement(), answer.correctAction());
            return new Verdict(agrees, critique, Map.of("same_action", agrees));
        });
    }

    public Verdict reply(RunContext context, String ticket, String facts, Decision decision, String reply) {
        String user = Sections.of(
                "TICKET", ticket,
                "FACTS", facts,
                "DECISION", decision.describe(),
                "REPLY", withoutSignature(reply));
        return ask(context, "judge-reply", user, ReplyVerdict.class, answer -> {
            List<String> unsupported = answer.claims().stream()
                    .filter(claim -> claim.support() != Support.SUPPORTED)
                    .map(claim -> "The facts do not support this claim: " + claim.claim())
                    .toList();
            return Verdict.ofReply(
                    decision, unsupported, answer.announcedAction(), answer.answersQuestion() == YesNo.YES);
        });
    }

    /** The judge would report the signature as an unsupported claim. */
    static String withoutSignature(String reply) {
        String text = reply.strip();
        return text.endsWith(Prompts.SIGNATURE)
                ? text.substring(0, text.length() - Prompts.SIGNATURE.length()).strip()
                : text;
    }

    private <T> Verdict ask(
            RunContext context, String prompt, String user, Class<T> type, Function<T, Verdict> verdict) {
        Request request = new Request(context.models().judge(), prompts.load(prompt, context.promptLabel()), user);
        try {
            return verdict.apply(model.structured(context, request, type));
        } catch (UnreadableAnswerException error) {
            // An unreadable verdict must not let anything through.
            return Verdict.failed("The judge returned no valid verdict: " + error.getMessage());
        }
    }
}
