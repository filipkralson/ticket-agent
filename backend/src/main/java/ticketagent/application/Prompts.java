package ticketagent.application;

import static java.util.stream.Collectors.joining;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.PromptText;
import ticketagent.domain.Action;
import ticketagent.domain.Category;

/**
 * Prompts of the agent and the checks. They are edited in Langfuse, the files in resources/prompts are the
 * defaults and the fallback.
 *
 * <p>Definitions of actions and categories stay in code because the graph logic depends on them. They are inserted
 * into prompts as variables in double curly braces.
 */
public class Prompts {
    public static final String PRODUCTION = "production";
    public static final String SIGNATURE = "Customer Support";
    public static final List<String> NAMES =
            List.of("triage", "investigate", "decide", "decide-retry", "draft", "judge-decision", "judge-reply");

    private static final String ACTION_GUIDE = """
            Actions:
            %s
            First tell whether the goods are faulty (the defect rules apply) or the customer merely does not want them
            (the return rules apply).
            Also check the exceptions for the given type of goods."""
            .formatted(bullets(actions()));
    private static final Map<String, String> VARIABLES = Map.of(
            "action_guide", ACTION_GUIDE,
            "categories", bullets(categories()),
            "legal_rule", Category.LEGAL_RULE,
            "signature", SIGNATURE);
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{\\s*(\\w+)\\s*}}");

    private final PromptRepository repository;
    private final Map<String, String> defaults = new LinkedHashMap<>();

    public Prompts(PromptRepository repository) {
        this.repository = repository;
        NAMES.forEach(name -> defaults.put(name, read(name)));
    }

    /** Not every prompt needs the label: the others come from production, or else from the application. */
    public PromptText load(String name, String label) {
        PromptText prompt = stored(name, label).orElseGet(() -> new PromptText(name, defaults.get(name), null));
        // An unknown variable is left alone so that it shows in the trace.
        String text = VARIABLE.matcher(prompt.text())
                .replaceAll(m -> Matcher.quoteReplacement(VARIABLES.getOrDefault(m.group(1), m.group())));
        return new PromptText(name, text, prompt.version());
    }

    /** Called at the start of every ticket so that a moved label takes effect immediately. */
    public void refresh(String label) {
        repository.refresh(NAMES, PRODUCTION);
        if (!label.equals(PRODUCTION)) {
            repository.refresh(NAMES, label);
        }
    }

    /** The versions that are really taken from the repository now. */
    public Map<String, Integer> versions(String label) {
        Map<String, Integer> versions = new LinkedHashMap<>();
        NAMES.forEach(name -> stored(name, label).ifPresent(prompt -> versions.put(name, prompt.version())));
        return versions;
    }

    public boolean hasLabel(String label) {
        return NAMES.stream().anyMatch(name -> repository.find(name, label).isPresent());
    }

    public List<String> publishMissing() {
        return repository.publishMissing(defaults);
    }

    /** Options in the shape the decision model expects. */
    static Map<String, String> actions() {
        Map<String, String> options = new LinkedHashMap<>();
        Arrays.stream(Action.values()).forEach(action -> options.put(action.toString(), action.meaning));
        return options;
    }

    static Map<String, String> categories() {
        Map<String, String> options = new LinkedHashMap<>();
        Arrays.stream(Category.values()).forEach(category -> options.put(category.toString(), category.meaning));
        return options;
    }

    private Optional<PromptText> stored(String name, String label) {
        return repository.find(name, label).or(() -> repository.find(name, PRODUCTION));
    }

    private static String bullets(Map<String, String> options) {
        return options.entrySet().stream()
                .map(option -> "- " + option.getKey() + ": " + option.getValue())
                .collect(joining("\n"));
    }

    private static String read(String name) {
        try (InputStream file = Prompts.class.getResourceAsStream("/prompts/" + name + ".md")) {
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }
}
