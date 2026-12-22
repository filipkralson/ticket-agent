---
name: Ticket agent
colors:
  shell: "#123a31"
  shell-2: "#1b4d41"
  shell-text: "#cfe2da"
  ground: "#e6eeea"
  paper: "#ffffff"
  ink: "#10261f"
  soft: "#48635a"
  rule: "#c2d2cb"
  control: "#6b857b"
  lamp: "#ffb21a"
  pass: "#0d7a4f"
  fail: "#b3261a"
typography:
  heading: { fontFamily: "Sofia Sans Condensed", fontWeight: 750, lineHeight: 1.12 }
  h1: { fontSize: 2.125rem }
  h2: { fontSize: 1.5rem }
  body: { fontFamily: "Sofia Sans", fontSize: 1rem, lineHeight: 1.5 }
  small: { fontSize: 0.9375rem }
  log: { fontFamily: "ui-monospace", fontSize: 0.875rem }
rounded:
  control: 3px
  surface: 0
---

# The pass

Nothing costly leaves the kitchen until a human has checked it. Waiting tickets hang on a rail above everything else.
The values are in `frontend/app/globals.css`.

## Rules

- **As little text and as few elements as possible.** Everything is on the screen once. A label that only repeats a
  heading or a shape is removed.
- **The default state is not described.** A sent ticket has no label, a zero row in the overview is not shown.
- **Details are one click away:** prompts, tools, criteria and facts.
- **Yellow (`lamp`) only means “waiting for a human”.** Never a highlight, a warning or decoration.
- **State is never shown by colour alone.** A word or an icon with a description for screen readers goes with it.

## Colours

Dark green (`shell`) carries the header, the pass and the main button. The background is light green (`ground`), reading
happens on white (`paper`). `pass` and `fail` belong only to the result of a check and to an error. Data in the overview
has a single colour, `shell`.

## Type

Sofia Sans Condensed for headings and docket names, Sofia Sans for everything else, with tabular figures. A monospaced
font only for prompts and error output.

## Elements

- **Docket:** white, sharp edges, a clip on the rail. The selected one is all yellow with a dark clip. A new one swings
  into place when it arrives, which is the only prominent animation.
- **Decision:** a yellow panel. The heading is a question (“Refund €99?”), then the reason, the reply and two buttons.
- **Trail:** a vertical line with dots. Tick and cross only for checks, an empty circle is a step still to come.
- **Buttons:** filled for the main action, outlined for a secondary one, underlined text for a helper.
- **Overview:** one block is one ticket, a value stands right next to its bar. No large number cards.

## Layout

Three columns: list, ticket, trail. Below 1240 px the trail moves under the ticket, below 800 px everything is stacked
and a button opens the list. Motion respects the system setting.
