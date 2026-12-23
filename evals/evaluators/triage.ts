/** Is the ticket in the right category? */
function evaluate({ observation, experiment }) {
  const got = observation.output?.category;
  const want = experiment?.itemExpectedOutput?.category;
  return {
    scores: [
      { name: "correct_category", dataType: "BOOLEAN", value: got === want, comment: `${got}, expected ${want}` },
    ],
  };
}
