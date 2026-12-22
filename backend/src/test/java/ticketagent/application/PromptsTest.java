package ticketagent.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import ticketagent.application.port.PromptText;
import ticketagent.infrastructure.langfuse.LangfuseOff;

/** Where prompts come from: the version under test, production, or the text from the application. */
class PromptsTest {

    @Test
    void testedLabelWinsAndMissingPromptsFallBack() {
        Map<String, String> stored = Map.of(
                "draft/production", "live", "draft/staging", "new {{signature}} {{unknown}}",
                "triage/production", "t");
        Prompts prompts = new Prompts(new LangfuseOff() {
            @Override
            public Optional<PromptText> find(String name, String label) {
                return Optional.ofNullable(stored.get(name + "/" + label)).map(t -> new PromptText(name, t, 1));
            }
        });
        assertThat(prompts.load("draft", "production").text()).isEqualTo("live");
        assertThat(prompts.load("draft", "staging").text()).isEqualTo("new Customer Support {{unknown}}");
        assertThat(prompts.load("triage", "staging").text()).isEqualTo("t");
        assertThat(prompts.load("investigate", "staging").version()).isNull();
        assertThat(prompts.versions("staging")).containsOnlyKeys("draft", "triage");
        assertThat(prompts.hasLabel("staging")).isTrue();
        assertThat(prompts.hasLabel("typo")).isFalse();
    }

    @Test
    void withoutLangfuseEveryDefaultIsComplete() {
        Prompts prompts = new Prompts(new LangfuseOff());
        for (String name : Prompts.NAMES) {
            PromptText prompt = prompts.load(name, Prompts.PRODUCTION);
            assertThat(prompt.text()).isNotBlank().doesNotContain("{{");
            assertThat(prompt.version()).isNull();
        }
    }
}
