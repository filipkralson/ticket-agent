/** Was the right rule of the shop found? The agent receives the first three. */
function evaluate({ observation, experiment }) {
  const found = observation.output?.articles ?? [];
  const want = experiment?.itemExpectedOutput?.article;
  const comment = `${found.join(", ")}, expected ${want}`;
  return {
    scores: [
      { name: "first", dataType: "BOOLEAN", value: found[0] === want, comment },
      { name: "in_top_three", dataType: "BOOLEAN", value: found.includes(want), comment },
    ],
  };
}
