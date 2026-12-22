package ticketagent.domain;

/** A line of the activity log: a model call, a tool call, an error. */
public record Event(String kind, String text, String detail, double at) {}
