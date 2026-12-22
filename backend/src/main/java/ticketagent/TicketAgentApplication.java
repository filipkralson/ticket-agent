package ticketagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * API for the web: customer tickets, their tracking and approval. The pages themselves are in the frontend folder.
 *
 * <p>The application has no login of its own, the proxy handles it (Caddyfile). Outside a container it
 * therefore listens on localhost only.
 */
@SpringBootApplication
@EnableConfigurationProperties(Settings.class)
public class TicketAgentApplication {
    public static void main(String[] args) {
        SpringApplication.run(TicketAgentApplication.class, args);
    }
}
