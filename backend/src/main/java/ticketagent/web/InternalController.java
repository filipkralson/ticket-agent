package ticketagent.web;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ticketagent.application.EvaluationService;
import ticketagent.application.EvaluationService.JudgeCase;
import ticketagent.application.EvaluationService.Setup;
import ticketagent.application.ModelChoice;
import ticketagent.application.Prompts;
import ticketagent.application.port.Tracing;
import ticketagent.application.port.Workflow;
import ticketagent.application.port.Workflow.Message;
import ticketagent.domain.Article;
import ticketagent.domain.Models;
import ticketagent.domain.Progress;
import ticketagent.domain.Status;
import ticketagent.domain.Triage;
import ticketagent.domain.Verdict;

/** Single steps for evaluations (the evals folder). Only inside the container network, see {@link PathGuard}. */
@RestController
@RequestMapping("/internal")
class InternalController {

    /** @param <T> the input of a dataset case */
    record Evaluation<T>(T input, Models models, String promptLabel, Tracing.Parent trace) {
        Setup setup() {
            return new Setup(models, promptLabel, trace);
        }
    }

    record Query(String query) {}

    record Text(String text) {}

    record Settings(
            Models models,
            List<String> chatModels,
            List<String> decisionModels,
            Map<String, Integer> prompts,
            boolean labelFound) {}

    record Found(List<String> articles) {}

    /** @param outcome the final status, or awaiting_approval */
    record Outcome(Status outcome, Progress state) {}

    private final EvaluationService evaluations;
    private final ModelChoice models;
    private final Prompts prompts;

    InternalController(EvaluationService evaluations, ModelChoice models, Prompts prompts) {
        this.evaluations = evaluations;
        this.models = models;
        this.prompts = prompts;
    }

    @GetMapping("/settings")
    Settings settings(@RequestParam(defaultValue = Prompts.PRODUCTION) String label) {
        prompts.refresh(label);
        return new Settings(
                models.defaults(),
                models.chatModels(),
                models.decisionModels(),
                prompts.versions(label),
                prompts.hasLabel(label));
    }

    /** Uploads the prompts missing from Langfuse. */
    @PostMapping("/prompts")
    List<String> publishPrompts() {
        return prompts.publishMissing();
    }

    @PostMapping("/evaluate/triage")
    Triage triage(@RequestBody Evaluation<Text> evaluation) {
        return evaluations.triage(evaluation.setup(), evaluation.input().text());
    }

    @PostMapping("/evaluate/retrieval")
    Found retrieval(@RequestBody Evaluation<Query> evaluation) {
        List<Article> found = evaluations.retrieval(evaluation.setup(), evaluation.input().query());
        return new Found(found.stream().map(Article::id).toList());
    }

    @PostMapping("/evaluate/judge_decision")
    Verdict judgeDecision(@RequestBody Evaluation<JudgeCase> evaluation) {
        return evaluations.judgeDecision(evaluation.setup(), evaluation.input());
    }

    @PostMapping("/evaluate/judge_reply")
    Verdict judgeReply(@RequestBody Evaluation<JudgeCase> evaluation) {
        return evaluations.judgeReply(evaluation.setup(), evaluation.input());
    }

    @PostMapping("/evaluate/workflow")
    Outcome workflow(@RequestBody Evaluation<Message> evaluation) {
        Workflow.Result result = evaluations.workflow(evaluation.setup(), evaluation.input());
        Status outcome = result.review() == null ? result.state().status() : Status.AWAITING_APPROVAL;
        return new Outcome(outcome, result.state());
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    Map<String, String> failed(Exception error) {
        return Map.of("detail", error.getClass().getSimpleName() + ": " + error.getMessage());
    }
}
