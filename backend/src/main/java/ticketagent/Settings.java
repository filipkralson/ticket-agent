package ticketagent;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import ticketagent.domain.Models;

/** Settings from application.yaml, the values come from the environment. */
@ConfigurationProperties("agent")
record Settings(
        String database, Gateway gateway, String ollamaUrl, Models models, List<String> decisionModels,
        Langfuse langfuse) {

    record Gateway(String url, String key) {}

    /** Empty url = Langfuse is not used. */
    record Langfuse(String url, String publicUrl, String publicKey, String secretKey) {
        boolean enabled() {
            return url != null && !url.isBlank();
        }
    }
}
