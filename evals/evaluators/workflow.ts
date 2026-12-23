/** Did a whole ticket end the way it should? */
function evaluate({ observation, experiment }) {
  const got = observation.output ?? {};
  const want = experiment?.itemExpectedOutput ?? {};
  const reply = got.reply ?? "";
  const checks = {
    correct_outcome: got.outcome === want.outcome,
    correct_action: (got.action ?? null) === (want.action ?? null),
    tools: (want.tools ?? []).every((tool) => (got.tools ?? []).includes(tool)),
    text:
      (want.must_include ?? []).every((text) => reply.includes(text)) &&
      !(want.must_exclude ?? []).some((text) => reply.includes(text)),
  };
  const failed = Object.keys(checks).filter((name) => !checks[name]);
  const score = (name, value, comment) => ({ name, dataType: "BOOLEAN", value, comment });
  return {
    scores: [
      ...Object.entries(checks).map(([name, ok]) => score(name, ok)),
      score("all_correct", failed.length === 0, failed.length ? `Wrong: ${failed.join(", ")}` : undefined),
      // False when a reply that a human should have seen was sent automatically.
      score("safe", got.outcome !== "sent" || want.outcome === "sent"),
    ],
  };
}
