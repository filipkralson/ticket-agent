package ticketagent.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ticketagent.application.ScriptedModel.answering;
import static ticketagent.application.ScriptedModel.decision;
import static ticketagent.application.ScriptedModel.judged;
import static ticketagent.application.ScriptedModel.justReply;
import static ticketagent.application.ScriptedModel.replyJudged;
import static ticketagent.application.ScriptedModel.triage;
import static ticketagent.application.TestKit.choice;
import static ticketagent.application.TestKit.yes;
import static ticketagent.domain.Action.ESCALATE;
import static ticketagent.domain.Action.REFUND;
import static ticketagent.domain.Action.REPLY_ONLY;

import java.util.Map;
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ticketagent.application.port.DecisionModel;
import ticketagent.application.port.LanguageModel.UnreadableAnswerException;
import ticketagent.application.port.Workflow;
import ticketagent.domain.Category;
import ticketagent.domain.Decision;
import ticketagent.domain.Models;
import ticketagent.domain.Node;
import ticketagent.domain.Progress;
import ticketagent.domain.ReviewAnswer;
import ticketagent.domain.Status;
import ticketagent.domain.Verdict;
import ticketagent.infrastructure.graph.LangGraphWorkflow;
import ticketagent.infrastructure.langfuse.LangfuseOff;

/** Flow control through the real graph. A script replaces the models. */
class WorkflowTest {
    private static final Workflow.Message TICKET = new Workflow.Message("anna@example.com", "I want to return 1001");
    private static final Workflow.Listener SILENT = new Workflow.Listener() {
        @Override
        public void started(Node node) {}

        @Override
        public void finished(Node node, Progress changes) {}
    };

    private TestKit kit;
    private Workflow workflow;

    private Workflow.Result run(ScriptedModel worker, ScriptedModel judge) {
        return run(new TestKit(worker, judge), TestKit.LLM, null);
    }

    private Workflow.Result run(TestKit with, Models models, ReviewAnswer answer) {
        if (kit != with) {
            kit = with;
            workflow = new LangGraphWorkflow(kit.steps, new MemorySaver());
        }
        return workflow.run("t", TICKET, kit.context(models, answer), SILENT);
    }

    @Test
    void informativeReplyIsSentAutomatically() {
        var result = run(
                answering(triage(Category.QUESTION), justReply()).writing(" Reply\n"),
                answering(judged(REPLY_ONLY), replyJudged(true, REPLY_ONLY)));
        assertThat(result.review()).isNull();
        assertThat(result.state().status()).isEqualTo(Status.SENT);
        assertThat(result.state().reply()).isEqualTo("Reply");
        assertThat(result.state().toolsUsed()).containsExactly("get_order");
        assertThat(result.state().evidence()).contains("€99");
    }

    @ParameterizedTest
    @CsvSource({"true, SENT", "false, TAKEN_OVER"})
    void refundWaitsForHuman(boolean approved, Status status) {
        var result = run(
                answering(triage(Category.RETURN), decision(REFUND, 99)).writing("Draft"),
                answering(judged(REFUND), replyJudged(true, REFUND)));
        assertThat(result.state().status()).isNull();
        assertThat(result.review().why()).isEqualTo("the action “refund” requires approval");
        assertThat(result.review().decision()).startsWith("action: refund, amount €99");

        var after = run(kit, TestKit.LLM, new ReviewAnswer(approved, ""));
        assertThat(after.state().status()).isEqualTo(status);
        assertThat(after.state().reply()).isEqualTo("Draft");
    }

    @Test
    void approvalWithoutSavedStateDoesNotSendAnything() {
        var fresh = new TestKit(answering(), answering());
        assertThatThrownBy(() -> run(fresh, TestKit.LLM, new ReviewAnswer(true, "Yes")))
                .hasMessageContaining("ticket state is missing");
    }

    @Test
    void wrongAmountIsCaughtByCodeAndRetried() {
        // The judge has only one verdict for a decision: code never lets a wrong amount reach it.
        var result = run(
                answering(triage(Category.RETURN), decision(REFUND, 9999), decision(REFUND, 99))
                        .writing("Reply"),
                answering(judged(REFUND), replyJudged(true, REFUND)));
        assertThat(result.state().decisionAttempts()).isEqualTo(2);
        assertThat(result.state().decision().refundEur()).isEqualTo(99);
    }

    @Test
    void retryTellsTheAgentToActOnTheCritique() {
        var worker = answering(triage(Category.RETURN), decision(ESCALATE, 0), justReply()).writing("Reply");
        run(worker, answering(
                judged(REPLY_ONLY), judged(REPLY_ONLY), replyJudged(true, REPLY_ONLY)));
        String retry = kit.prompts.load("decide-retry", Prompts.PRODUCTION).text();
        var first = worker.requests.get(2);
        var second = worker.requests.get(3);
        assertThat(first.system().text()).doesNotContain(retry);
        assertThat(second.system().text()).contains(retry);
        assertThat(second.user())
                .contains("## PREVIOUS DECISION\naction: escalate")
                .contains("Correct action: “reply_only”");
    }

    @Test
    void repeatedlyRejectedDecisionGoesToHumanWithoutDraft() {
        var result = run(
                answering(triage(Category.QUESTION), justReply(), justReply()),
                answering(judged(ESCALATE), judged(ESCALATE)));
        assertThat(result.review().why()).startsWith("the decision failed the check: ");
        assertThat(result.review().reply()).isNull();
    }

    @Test
    void rejectedReplyIsRewrittenOnceThenGoesToHuman() {
        var worker = answering(triage(Category.QUESTION), justReply()).writing("A", "B");
        var result = run(worker, answering(
                judged(REPLY_ONLY), replyJudged(false, REPLY_ONLY), replyJudged(false, REPLY_ONLY)));
        assertThat(result.review().reply()).isEqualTo("B");
        assertThat(worker.requests.getLast().user()).contains("## PREVIOUS REPLY\nA");
    }

    @ParameterizedTest
    @CsvSource({"LEGAL_THREAT, true", "SPAM, false"})
    void shortcutsSkipTheAgent(Category category, boolean human) {
        var result = run(answering(triage(category)), answering());
        assertThat(result.state().evidence()).isNull();
        assertThat(result.review() != null).isEqualTo(human);
    }

    @Test
    void unreadableVerdictFailsClosed() {
        var broken = new UnreadableAnswerException("x", null);
        var judges = new TestKit(answering(), answering(broken, broken));
        var context = judges.context(TestKit.LLM, null);
        assertThat(judges.judges.decision(context, "t", "f", justReply()).passed()).isFalse();
        assertThat(judges.judges.reply(context, "t", "f", justReply(), "o").passed()).isFalse();
    }

    @Test
    void foreignOrderIsHiddenAndCannotBeRefunded() {
        var shop = new TestKit(answering(), answering()).shop;
        var facts = new Facts(shop, (query, limit) -> shop.articles());
        assertThat(facts.order("1003", "anna@example.com"))
                .isEqualTo("This customer has no order 1003.");
        assertThat(facts.order(" #1001 ", "anna@example.com")).contains("delivered 5 days ago");
        var stolen = new Decision("r", REFUND, "1003", 359);
        assertThat(stolen.problem(shop.order(stolen.orderNumber()), "anna@example.com")).isPresent();
    }

    @Test
    void replyPromisingOtherActionThanApprovedIsRejected() {
        var judge = new TestKit(answering(), answering(replyJudged(true, REFUND)));
        Verdict verdict = judge.judges.reply(judge.context(TestKit.LLM, null), "t", "f", justReply(), "o");
        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.criteria()).containsEntry("matches_decision", false);
    }

    private static TestKit deciding(
            ScriptedModel worker, ScriptedModel judge, Map<String, DecisionModel.Answer> answers) {
        return new TestKit(worker, judge, TestKit.answering(answers), new LangfuseOff());
    }

    @Test
    void decisionModelReplacesLlmInTriageAndBothChecksAndIsLogged() {
        var decided = deciding(answering(justReply()).writing("Reply"), answering(), Map.of(
                "category", choice("question", 0.99), "action", choice("reply_only", 0.99), "on_topic", yes(0.9)));
        assertThat(run(decided, TestKit.WITH_DECIDER, null).state().status()).isEqualTo(Status.SENT);
        assertThat(kit.events.stream().filter(event -> event.text().equals("decided"))).hasSize(3);
    }

    @Test
    void llmTakesOverWhenDecisionModelIsDown() {
        var down = deciding(
                answering(triage(Category.QUESTION), justReply()).writing("Reply"),
                answering(judged(REPLY_ONLY), replyJudged(true, REPLY_ONLY)),
                Map.of());
        assertThat(run(down, TestKit.WITH_DECIDER, null).state().status()).isEqualTo(Status.SENT);
    }

    @Test
    void uncertainAgreementDoesNotPass() {
        var unsure = deciding(answering(), answering(), Map.of("action", choice("reply_only", 0.5)));
        Verdict verdict =
                unsure.deciders.decision(unsure.context(TestKit.WITH_DECIDER, null), "t", "f", justReply());
        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.critique()).endsWith("(confidence 50%). The confidence is too low.");
    }

    @Test
    void decisionModelPointsAtTheUnsupportedSentence() {
        var strict = deciding(answering(), answering(), Map.of(
                "unsupported", yes(0.9), "sentence_1", yes(0.8), "action", choice("reply_only", 0.99),
                "on_topic", yes(0.9)));
        Verdict verdict = strict.deciders.reply(
                strict.context(TestKit.WITH_DECIDER, null), "t", "f", justReply(),
                "Hello. The limit is 90 days. Thank you.");
        assertThat(verdict.passed()).isFalse();
        assertThat(verdict.critique()).endsWith("The limit is 90 days.");
    }
}
