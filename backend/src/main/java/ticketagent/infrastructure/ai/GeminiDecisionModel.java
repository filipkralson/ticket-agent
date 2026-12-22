package ticketagent.infrastructure.ai;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import ticketagent.application.RunContext;
import ticketagent.application.port.DecisionModel;
import ticketagent.application.port.Observation;
import ticketagent.infrastructure.Json;

/** Gemini Decisions API through LiteLLM's pass-through address. Only the gateway knows the Google key. */
public class GeminiDecisionModel implements DecisionModel {

    private record Reply(Map<String, Answer> answers, Usage usage) {}

    private record Usage(long totalInputTokens) {}

    private final RestClient gateway;

    public GeminiDecisionModel(RestClient gateway) {
        this.gateway = gateway;
    }

    @Override
    public Map<String, Answer> ask(RunContext context, String input, Map<String, Question> questions) {
        String name = context.models().decision();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", name.replaceFirst("^google/", ""));
        body.put("input", input);
        body.put("questions", questions);
        long started = System.nanoTime();
        Map<String, Answer> answers;
        try (Observation span = context.observation().child(Observation.Kind.GENERATION, name, body)) {
            span.model(name);
            try {
                Reply reply = gateway.post()
                        .uri("/gemini/v1beta/decisions")
                        .body(body)
                        .retrieve()
                        .body(Reply.class);
                answers = checked(reply, questions);
                span.output(answers);
                span.tokens(reply.usage() == null ? 0 : reply.usage().totalInputTokens(), 0);
            } catch (RestClientException | UnavailableException error) {
                span.failed(error.getMessage());
                context.log("error", "Decision model " + name + " failed: " + error.getMessage(), "");
                throw new UnavailableException(error.getMessage(), error);
            }
        }
        String summary = answers.entrySet().stream()
                .map(answer -> answer.getKey() + ": " + show(answer.getValue()))
                .collect(Collectors.joining(", "));
        context.log(
                "decision",
                "Decision model %s decided in %s. %s".formatted(name, SpringAiLanguageModel.seconds(started), summary),
                input + "\n\n" + Json.MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(questions));
        return answers;
    }

    private static Map<String, Answer> checked(Reply reply, Map<String, Question> questions) {
        Map<String, Answer> answers = reply == null || reply.answers() == null ? Map.of() : reply.answers();
        String missing = questions.entrySet().stream()
                .filter(question -> !complete(answers.get(question.getKey()), question.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.joining(", "));
        if (!missing.isEmpty()) {
            throw new UnavailableException("missing answer to " + missing, null);
        }
        return answers;
    }

    private static boolean complete(Answer answer, Question question) {
        if (answer == null) {
            return false;
        }
        return question.criteria() == null
                ? answer.noul() != null
                : answer.choice() != null && answer.confidence() != null;
    }

    private static String show(Answer answer) {
        return answer.choice() == null
                ? "yes " + percent(answer.noul())
                : answer.choice() + " " + percent(answer.confidence());
    }

    private static String percent(double share) {
        return String.format(Locale.ROOT, "%.0f%%", share * 100);
    }
}
