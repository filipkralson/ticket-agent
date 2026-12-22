---
version: 1
slug: "frontend-app"
primary_target: "frontend/app"
related_targets: []
---

# Ticket agent frontend

Operate mode. Scope: `/` customer, `/operator` queue and approval, `/operator/overview` numbers. Replaces static pages.
Audience: presenters with their audience and a support operator, equally important. A screen in an office or on a projector, daylight, hence a light background.

## Direction contract

- **THESIS:** Nothing costly leaves the kitchen until a human has checked it. Waiting tickets hang on the pass above everything else. Rejects a queue where waiting is just another label in a list.
- **OWN-WORLD:** Dark green tiles, a stainless steel rail, white dockets with an amber clip. Amber only for what waits for a human. Sofia Sans Condensed in headings, Sofia Sans in text. Sharp edges, small radii only on controls.
- **STORY:** The operator sees what is waiting, reads the reason, the facts and the draft, decides and gets the next docket. The audience sees the agent's real path on the right, including returns for a retry.
- **FIRST VIEWPORT:** A green 60 px header, below it the pass with dockets, then three columns: queue 312 px, message with the amber decision, agent's path 420 px. For a message of usual length the Approve and send button is visible without scrolling; for a long one the order reason, reply, button takes precedence.
- **FORM:** The pass of a restaurant kitchen, 5th in the list, seed:d6c88f66c676245d. Signature element: a docket swings onto the rail on arrival, after an approval the next one opens.
- **FINISH:** "unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance"
