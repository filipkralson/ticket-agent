package ticketagent.domain;

/** The human's answer. An empty text with an approval means the draft is sent unchanged. */
public record ReviewAnswer(boolean approved, String reply) {}
