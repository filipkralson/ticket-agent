package ticketagent.domain;

import java.util.Objects;

public record Triage(String reason, Category category) {
    public Triage {
        Objects.requireNonNull(reason, "missing reason");
        Objects.requireNonNull(category, "missing category");
    }
}
