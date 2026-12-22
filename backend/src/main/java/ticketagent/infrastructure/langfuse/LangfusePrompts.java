package ticketagent.infrastructure.langfuse;

import com.langfuse.client.LangfuseClient;
import com.langfuse.client.core.LangfuseClientApiException;
import com.langfuse.client.core.LangfuseClientException;
import com.langfuse.client.core.RequestOptions;
import com.langfuse.client.resources.prompts.requests.GetPromptRequest;
import com.langfuse.client.resources.prompts.types.CreatePromptRequest;
import com.langfuse.client.resources.prompts.types.CreateTextPromptRequest;
import com.langfuse.client.resources.prompts.types.Prompt;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ticketagent.application.Prompts;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.PromptText;

public class LangfusePrompts implements PromptRepository {
    private static final Logger log = LoggerFactory.getLogger(LangfusePrompts.class);
    private static final RequestOptions QUICK =
            RequestOptions.builder().timeout(3, TimeUnit.SECONDS).build();

    private record Key(String name, String label) {}

    private final LangfuseClient client;
    private final Map<Key, PromptText> known = new ConcurrentHashMap<>();

    public LangfusePrompts(LangfuseClient client) {
        this.client = client;
    }

    @Override
    public Optional<PromptText> find(String name, String label) {
        return Optional.ofNullable(known.get(new Key(name, label)));
    }

    @Override
    public void refresh(Collection<String> names, String label) {
        for (String name : names) {
            try {
                fetch(name, label).ifPresentOrElse(
                        prompt -> known.put(new Key(name, label), prompt),
                        () -> known.remove(new Key(name, label)));
            } catch (LangfuseClientException error) {
                log.warn("Prompts could not be refreshed: {}", error.getMessage());
                return;
            }
        }
    }

    @Override
    public List<String> publishMissing(Map<String, String> defaults) {
        List<String> created = new ArrayList<>();
        defaults.forEach((name, text) -> {
            if (fetch(name, "latest").isEmpty()) {
                client.prompts().create(CreatePromptRequest.of(CreateTextPromptRequest.builder()
                        .name(name)
                        .prompt(text)
                        .labels(List.of(Prompts.PRODUCTION))
                        .commitMessage("Default text from the application")
                        .build()));
                created.add(name);
            }
        });
        return created;
    }

    private Optional<PromptText> fetch(String name, String label) {
        try {
            Prompt prompt =
                    client.prompts().get(name, GetPromptRequest.builder().label(label).build(), QUICK);
            return prompt.getText().map(text -> new PromptText(name, text.getPrompt(), text.getVersion()));
        } catch (LangfuseClientApiException error) {
            if (error.statusCode() == 404) {
                return Optional.empty(); // the text from the application is used
            }
            throw error;
        }
    }
}
