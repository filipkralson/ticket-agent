/**
 * Does a check in the workflow agree with the manual label?
 * Agreement alone is misleading: a judge that approves everything gets 50%. That is why wrong and correct outputs have
 * a score of their own. The average of mistake_caught is the recall, the most important number.
 */
function evaluate({ observation, experiment }) {
  const passed = observation.output?.passed;
  const good = experiment?.itemExpectedOutput?.good;
  const agrees = passed === good;
  const comment = observation.output?.critique || undefined;
  return {
    scores: [
      { name: "matches_label", dataType: "BOOLEAN", value: agrees, comment },
      { name: good ? "correct_accepted" : "mistake_caught", dataType: "BOOLEAN", value: agrees, comment },
    ],
  };
}
