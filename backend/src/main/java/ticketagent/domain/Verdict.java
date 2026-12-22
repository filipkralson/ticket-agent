package ticketagent.domain;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The result of a check: passed, or failed and why. */
public record Verdict(boolean passed, String critique, Map<String, Boolean> criteria) {

    public static Verdict failed(String critique) {
        return new Verdict(false, critique, Map.of());
    }

    /** Builds the verdict on a reply from partial findings, whether an LLM judge or a decision model supplied them. */
    public static Verdict ofReply(Decision decision, List<String> unsupported, Action announced, boolean onTopic) {
        boolean matches = announced == decision.action();
        List<String> problems = new ArrayList<>(unsupported);
        if (!matches) {
            problems.add("The reply announces the action “%s”, the approved one is “%s”."
                    .formatted(announced, decision.action()));
        }
        if (!onTopic) {
            problems.add("The reply does not address what the customer asked.");
        }
        Map<String, Boolean> criteria = new LinkedHashMap<>();
        criteria.put("grounded", unsupported.isEmpty());
        criteria.put("matches_decision", matches);
        criteria.put("on_topic", onTopic);
        String critique = problems.isEmpty() ? "No factual errors." : String.join(" ", problems);
        return new Verdict(problems.isEmpty(), critique, criteria);
    }
}
