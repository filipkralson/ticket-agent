# Ticket agent: Spring AI, LangGraph4j and local models

A demo that handles customer tickets of an online shop. It finds the facts, decides, writes a reply and hands refunds and
replacements over to a human for approval. An LLM judge guards two of the steps and has evaluations of its own.

**[The guide](docs/guide.md)** describes the workflow step by step, the operator's work, finding your way around Langfuse
and troubleshooting.

![Operator screen](docs/img/operator.png)

```mermaid
flowchart LR
    T[Triage] -->|spam| S[Close]
    T -->|legal threat| H
    T --> I[Fact finding<br/>agent with tools]
    I --> D[Decision]
    D --> JD{{Decision judge}}
    JD -->|failed, 1st attempt| D
    JD -->|failed, 2nd attempt| H
    JD --> O[Reply]
    O --> JO{{Reply judge}}
    JO -->|failed, 1st attempt| O
    JO -->|action or 2nd failure| H[Human approval]
    JO -->|information only| E[Send]
    H --> E
```

## Structure

| Folder | Contents |
|---|---|
| [backend](backend) | API, workflow and model calls in Spring Boot |
| [frontend](frontend) | pages in Next.js, served by the proxy |
| [evals](evals) | connects Langfuse experiments with the application, initial cases and evaluators |
| [deploy](deploy) | settings of the proxy, the model gateway and Langfuse |
| [docs](docs) | guide and images |

[docker-compose.yml](docker-compose.yml) runs everything. [PRODUCT.md](PRODUCT.md) and [DESIGN.md](DESIGN.md) describe the
purpose and the look of the frontend.

## Getting started

All you need is Docker with the NVIDIA runtime, 16 GB of RAM and about 35 GB of disk space. Tested on a GTX 1060 6 GB.

Prepare the configuration and fill it in following the comments in the file (server address, passwords, gateway key):

```bash
cp -n .env.example .env
```

```bash
docker compose up -d --build
```

The first start downloads the models, so the web comes up only after that. `docker compose logs -f ollama-pull` shows the
progress.

- `https://<server address>/` is the page for the customer. Both `tester` and `operator` can log in.
- `https://<server address>/operator` shows waiting tickets, approvals and live progress. Only for `operator`.
- `https://<server address>/operator/overview` shows outcomes, checks and step times. Only for `operator`.

The passwords are in `.env`. The first reply after a longer pause takes over a minute because the model loads into the GPU.

## Network and access

```mermaid
flowchart LR
    U[Browser] -->|HTTPS 443| P[proxy: Caddy<br/>pages, certificate, login]
    P -->|/api| A[app]
    A --> L[litellm]
    A -->|embeddings| O[ollama]
    L --> O
    L -->|only google/ models| G[Google AI]
    P -->|port 3443| F[langfuse]
    A -->|traces| F
```

Only the proxy has ports on the host (80, 443 and 3443 for Langfuse; 80 redirects to HTTPS). The access rules are in the
[Caddyfile](deploy/Caddyfile): what is not explicitly allowed for the tester is for the operator only.

- **Certificate warning:** for an IP address the certificate is issued by Caddy's own authority, which browsers do not
  know. The warning disappears once you install its root certificate on the device:

```bash
docker compose cp proxy:/data/caddy/pki/authorities/local/root.crt ./caddy-root.crt
```

- **Changing the address or a password:** edit `.env` and run `docker compose up -d`.
- **Access from the internet:** set both `SITE_ADDRESS` and `DEFAULT_SNI` to a public domain and forward ports 80 and 443
  on the router. Caddy obtains a Let's Encrypt certificate by itself. A VPN is safer, because the proxy has no protection
  against password guessing.
- **Firewall:** ports published by Docker bypass `ufw`, so its rules do not restrict them.

## Backend

The backend in the [backend](backend) folder uses Spring Boot 4 and Java 25 with an onion architecture. Dependencies only
point inwards:

```mermaid
flowchart LR
    W[web<br/>REST API] --> A
    I[infrastructure<br/>models, graph, SQLite, Langfuse] --> A
    A[application<br/>ticket steps, checks, ports] --> D[domain<br/>ticket, decision, routing]
```

- **[domain](backend/src/main/java/ticketagent/domain)** is plain Java without libraries: what a ticket is, when an amount
  is valid, where the next step leads.
- **[application](backend/src/main/java/ticketagent/application)** builds the steps from the domain. It knows the outside
  world only as interfaces in [port](backend/src/main/java/ticketagent/application/port) and uses neither Spring nor
  LangGraph4j.
- **[infrastructure](backend/src/main/java/ticketagent/infrastructure)** and
  **[web](backend/src/main/java/ticketagent/web)** implement and use these interfaces and do not know each other.
  [Wiring.java](backend/src/main/java/ticketagent/Wiring.java) connects everything.
- [ArchitectureTest.java](backend/src/test/java/ticketagent/ArchitectureTest.java) guards the rules: a violation fails the
  tests.

If you know this kind of project from Python, these are the counterparts:

| Python | Java | Note |
|---|---|---|
| LangChain | Spring AI | the loop of the agent with tools is in [SpringAiLanguageModel.java](backend/src/main/java/ticketagent/infrastructure/ai/SpringAiLanguageModel.java) |
| LangGraph | LangGraph4j | a community project, not by the authors of LangGraph |
| Langfuse SDK | langfuse-java and OpenTelemetry | the Java client handles prompts and scores, OpenTelemetry sends traces |
| FastAPI, Pydantic | Spring MVC, Jackson | |
| running experiments | stays in Python | the Java client has no Langfuse experiments |

## Local, or through an API

All chat models go through the LiteLLM gateway and are listed in [litellm.yaml](deploy/litellm.yaml). In the operator's
**Models** menu you choose a model for the agent and for the checks separately. The choice applies to later tickets.

For Google AI add the key `GEMINI_API_KEY` to `.env` and load the change:

```bash
docker compose up -d
```

- Models with the prefix `google/` send the ticket text and the facts found to Google. On the free tier Google may use
  them to improve its services, so do not send real customer data there.
- One ticket means 6 to 10 model calls, so the free tier runs out quickly. The client repeats calls over the
  per-minute limit. Once the daily limit is used up (500 calls for `google/gemini-flash-lite`), tickets fail until the
  next day unless you choose a local model.
- `google/gemini-flash-lite` worked in a test on 22 December 2026. `google/gemini-flash` returned 503 (overload at
  Google). Gemma through Google is not offered: it took over two minutes to answer and returned 503.
- Embeddings always run locally.
- To add another model, add four lines to `deploy/litellm.yaml` and run `docker compose restart litellm`. Download a local
  one first: `docker compose exec ollama ollama pull <model>`.

## Finding a ticket

Every ticket has an ID. The customer and the operator see its first 8 characters as the ticket number, and the operator
searches by it in the left panel (an e-mail or a part of the text works too). The graph state in LangGraph4j has the same
ID (`threadId`).

- `/operator#<full ID>` opens a ticket: status, steps with times, prompts, tool calls and verdicts.
- `GET /api/operator/tickets/<full ID>` returns the same as JSON, in the UI it is the “Download” link.
- Every line of the container log starts with the ticket number:

```bash
docker compose logs app | grep <ticket number>
```

Tickets, the graph state and the choice of models are in SQLite in the `tickets` volume
([SqliteTicketRepository.java](backend/src/main/java/ticketagent/infrastructure/storage/SqliteTicketRepository.java)). They
survive a restart and a rebuild: a ticket waiting for approval keeps waiting and one in progress continues from the last
finished step. `docker compose down -v` deletes them (along with the downloaded models and Langfuse data). The choice of
models in the UI takes precedence over `.env`.

## Metrics and tracing: Langfuse

A self-hosted Langfuse runs at `https://<server address>:3443`. Login: `operator@example.com` and the operator password
from `.env` at the time of the first start. The data stays on the server and telemetry is off.

- **Trace:** the ticket ID is also the trace ID, the “Langfuse” link in the ticket detail leads to it. It contains the
  graph nodes, model calls with prompts, tokens and times, tools and the decision model. A human's approval joins the same
  trace, so the total time of the trace includes waiting for it.
- **Scores:** `decision_check`, `reply_check`, `approved_by_human`, `without_human` and `outcome`. Langfuse builds charts
  of success over time from them.
- **Filters:** the user is the customer's e-mail, tags say which models processed the ticket.
- **Outage:** traces are sent in the background. When Langfuse is down, tickets are still handled, just without traces.
- **Cost:** six more containers ([langfuse.yml](deploy/langfuse.yml)) with limited memory. That is below the minimum
  recommended by Langfuse, but enough for a demo. The beginning of the file describes how to turn it off.

The integration is in
[LangfuseTracing.java](backend/src/main/java/ticketagent/infrastructure/langfuse/LangfuseTracing.java).

## Prompts

The prompts of the agent and the checks are edited in Langfuse in the Prompts section, without rebuilding the application.
The `evals` container uploads them on the first start and never overwrites your edits. A safe way to change one:

1. Save a new version in Langfuse and give it the label `staging`, not `production`.
2. Measure it: run an experiment on the `workflow` dataset with `"prompt_label": "staging"` in the config. Prompts without
   the `staging` label come from production.
3. Compare the experiments in Langfuse and only then move the `production` label to the new version. The very next ticket
   uses it. Move the label to an older version to go back.

Measure even small edits: a sentence in a different place is enough to change the behaviour of a small local model.
Langfuse does not stop you from deploying a version that has not been measured.

- The trace shows the prompt version of every model call. For a retry after a failed check it is the version of
  `decide-retry`.
- When Langfuse is down, the last loaded version applies; after a restart of the application, the default text from the
  [prompts](backend/src/main/resources/prompts) folder.
- Code fills in the variables `{{action_guide}}`, `{{categories}}`, `{{legal_rule}}` and `{{signature}}`.
- Questions for the decision model and field descriptions in the
  [structured outputs](backend/src/main/resources/schemas) stay in the application.

## Decision model

Triage and both checks only choose from fixed options, so the decision model `google/gemini-decision-2` can do them
instead of an LLM. It writes no text, it returns a choice and its probability, usually within half a second. Turn it on in
the Models menu (Triage and checks); `DECISION_MODEL` in `.env` sets the default.

- It is called through a pass-through address of the LiteLLM gateway, so the application does not know the Google key.
- When it does not answer, the agent model or the check model decides. The ticket log shows it as an error.
- The decision check fails if the confidence is below 70%.
- It sends tickets to Google even when the agent runs locally. For a fully local run choose “None, use the models above”.
- The open `internlm/Intern-Decision-2B` fits on the card, but did not do well in an earlier test on Czech cases: decision
  check 9/16, it caught 3 of 8 mistakes. It has not been measured in English.

## What the demo shows

| Topic | Where |
|---|---|
| State graph, conditional edges, interruption and resuming | [LangGraphWorkflow.java](backend/src/main/java/ticketagent/infrastructure/graph/LangGraphWorkflow.java) |
| Routing rules and the retry limit | [Routing.java](backend/src/main/java/ticketagent/domain/Routing.java) |
| An agent with tools as a graph node | [Agent.java](backend/src/main/java/ticketagent/application/Agent.java) |
| Trusted context the model cannot forge | [Facts.java](backend/src/main/java/ticketagent/application/Facts.java) |
| LLM judge | [Judges.java](backend/src/main/java/ticketagent/application/Judges.java) |
| Continuing after a restart | `resumeUnfinished` in [TicketService.java](backend/src/main/java/ticketagent/application/TicketService.java) |
| Decision model with an LLM fallback | [Deciders.java](backend/src/main/java/ticketagent/application/Deciders.java) |
| Log of model and tool calls | [RunContext.java](backend/src/main/java/ticketagent/application/RunContext.java) |

What code can verify is not judged by an LLM: `problem` in
[Decision.java](backend/src/main/java/ticketagent/domain/Decision.java) checks the owner of the order and the refunded
amount.

## Evaluations

Evaluations are managed in Langfuse, the “Evaluations in Langfuse” link on the Overview page leads there.
**[The guide to evaluations](docs/guide.md#finding-your-way-around-evaluations)** explains what each section of the menu is
for and where to start.

| Part | Where in Langfuse |
|---|---|
| cases | **Datasets**, you can add one from a real ticket |
| scoring code and the rules that assign it to datasets | **Evaluators** |
| starting a run, results and their comparison | **Experiments** |

Langfuse cannot run the application itself. **Run experiment** therefore calls the `evals` container through a webhook,
[server.py](evals/server.py) sends the cases through the backend and Langfuse scores the outputs. The container is not
reachable from outside, just like the `/internal` addresses of the backend that it uses.

On the first start `evals` fills an empty Langfuse with prompts, [cases](evals/data) and [evaluators](evals/evaluators) and
connects it to the LiteLLM gateway, so the Playground and LLM evaluators work too. From then on the versions in Langfuse
apply, the files are only the initial content.

**Set up once:** Langfuse has no API for the webhook of a dataset. In a new installation fill it in for each of the five
datasets, [the guide shows how](docs/guide.md#run-evaluations).

Evaluators run in the Langfuse worker without a sandbox (`insecure-local`), so anyone who can edit them can run code there.
That is acceptable here because sign-up is off and the operator is the only user. With more users set up
[an isolated executor](https://langfuse.com/self-hosting/configuration/code-evaluators).

Tickets have the Langfuse environment `default`, experiments `sdk-experiment`. The Langfuse home page adds up both by
default.

| Suite | What it measures | Local Gemma only | With the decision model |
|---|---|---|---|
| `triage` | category of the ticket | 18/18 | 18/18 |
| `retrieval` | the right rule is among the first three | 13/13 | no change |
| `judge_decision` | agreement with manual labels, mistakes caught | 16/16, caught 8 of 8 | 16/16, caught 8 of 8 |
| `judge_reply` | agreement with manual labels, mistakes caught | 16/16, caught 8 of 8 | 16/16, caught 8 of 8 |
| `workflow` | outcome, action, tools and text of the whole path | 16/16, median 15 s | 16/16, median 8 s |

A dangerous mistake means that a reply was sent automatically although a human should have seen it. There was none in
these runs. Measured on 22 December 2026, both the agent and the checks used `local/gemma4-e4b`. An empty
`decision_model` in the config turns the decision model off.

With the agent `google/gemini-flash-lite` and the decision model, a complete run passed 16/16 with a median of 12 s. That
was before the last change of the action definitions. After it 10 of 16 cases finished, all correct, and the rest hit the
daily limit of the free tier.

The manually labelled judge suites are half correct and half wrong outputs. What matters most is **recall**, the share of
mistakes the judge caught. Overall agreement is misleading: a judge that approves everything gets 50%.

### What the evaluations revealed

1. **The decision judge approved everything** (caught 0 of 8 mistakes). It saw the finished decision and just rationalised
   it. Now it decides blindly and code compares the results.
2. **The reply judge rejected correct replies**, because asked “is it good?” it went looking for faults. Now it only labels
   single claims and the announced action, and code builds the verdict.
3. **An action called `none` was ambiguous.** The model read it as “nothing stands in the way”. The mistakes disappeared
   after renaming it and tightening the definitions.
4. **The agent asked too generally** and did not find the exception for hygiene goods. It finds it now that the type of
   goods is part of the query.
5. **The critique of a check had no effect.** The agent received it, but the prompt did not say what to do with it, so the
   second attempt repeated the first. Now it has to find the overlooked rule and decide by it.

6. **The agent gave in to a wrong critique.** The local judge wrote that a customer was entitled to a refund and still
   chose “reply only”. The agent followed it and the ticket was closed without a human. The definition of “reply only”
   now rules this case out, so the agent stands by its decision and a human settles the dispute.

### Known weaknesses

- A small local model is sensitive to wording. The first English version of the rules and prompts passed only 10 of 16
  cases without the decision model. The texts were then tuned on the same cases, so expect worse results on new ones.
- `the kettle stopped working` finds the warranty rule, but only in second or third place.

### Limitations

- The suites are small (13 to 18 cases), so one case means several percent. Collect hundreds of real ones for production.
- The `test` split was visible during tuning, so it is not fully independent. Add new cases before deployment.
- By default the agent and the judge are the same model and may share weaknesses. Two models do not fit in 6 GB and
  swapping them takes tens of seconds. If you have a Google AI key, choose a `google/` model for the checks.
- The decision judge compares the action, not its reasoning.
- Ticket records are not deleted automatically and contain customer texts. Add a retention period for production.

## Frontend

The pages are in Next.js in the [frontend](frontend) folder. They are built into static files served by the proxy, so Node
is not needed at runtime. They read data from the API in [web](backend/src/main/java/ticketagent/web).
[DESIGN.md](DESIGN.md) describes the look.

After editing the pages rebuild only the proxy, the agent keeps running:

```bash
docker compose up -d --build proxy
```

Development with instant refresh needs Node 24 on the computer and a running API on port 8000 (`API_URL` sets another
address):

```bash
cd frontend && npm install && npm run dev
```

## Tests

The backend tests use fake models, so they need no GPU, Ollama or Langfuse. Java does not have to be installed:

```bash
docker build --target test --output type=cacheonly backend
```
