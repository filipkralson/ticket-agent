# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Stack
Next.js (chosen by the user) on top of a Spring Boot API. Everything runs in Docker behind a Caddy proxy.

## Users
- **Presenters and their audience:** they show how an agent with tools, checks and human approval handles a ticket.
- **Support operator:** approves money, replacements and disputed cases, and finds out why a ticket ended the way it did.
- **Customer of the demo shop:** writes a message and waits for a reply.

The demo and the operator's work are equally important (confirmed by the user on 22 December 2026).

## Product Purpose
An exemplary demo of Spring AI and LangGraph4j on customer tickets of an online shop. Success: the audience understands
the path of a ticket without an explanation, and the operator decides quickly and safely on what waits for them.

## Positioning
The agent decides, an independent check reaches its own decision blindly and code compares them. A human always approves
money and replacements. Every step can be traced: prompt, tool call, verdict and time.

## Operating Context
Steps: triage, fact finding, decision, decision check, reply, reply check, human approval, sent. A check can return a
step for a retry once. Tickets are processed one at a time, take seconds to tens of seconds and are followed live.
In-depth traces and evaluations are in Langfuse, which the UI links to.

## Capabilities and Constraints
- Customer page, operator interface (queue, search, trail, log, approval, choice of models) and an overview with numbers.
- The overview shows the share handled without a human, results of checks and processing times, computed from real tickets.
- The customer must not see internal reasoning, verdicts or drafts. Customer and model text is never inserted as HTML.
- The proxy handles login: `tester` can only open the customer page, `operator` can go everywhere.
- The interface is in English. Terms: ticket, check, decision, action, trail (path of a ticket), trace (Langfuse record).

## Evidence on Hand
Eight fictional orders and six prepared messages in `backend/src/main/resources/shop.json`. There are only a few real
tickets, so the numbers in the overview must not pretend to be a large sample.

## Product Principles
- Waiting for a human is the most important state and must be seen first.
- The trail shows what really happened, not an illustration.
- Technical details are at hand but do not get in the way of a decision.
- An approval is final, so the reason and the reply must be visible together.

## Accessibility & Inclusion
Keyboard control, readable contrast, state never by colour alone, reduced motion according to the system setting.
