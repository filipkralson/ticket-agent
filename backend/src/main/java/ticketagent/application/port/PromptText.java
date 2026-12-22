package ticketagent.application.port;

/** @param version the version in Langfuse, or null for a text from the application */
public record PromptText(String name, String text, Integer version) {

    /** A trace can show only one version, so it shows the appended one. */
    public PromptText append(PromptText next) {
        return new PromptText(next.name, text + "\n" + next.text, next.version);
    }
}
