# Guide: how the system works and how to work with it

[README.md](../README.md) covers installation, the network and the choice of models. This guide explains what happens to
a ticket, how to work with the operator interface and how to find your way around Langfuse. The components and
technologies are in [the architecture](architecture.md).

1. [Overview](#1-overview)
2. [The path of a ticket step by step](#2-the-path-of-a-ticket-step-by-step)
3. [The operator's work](#3-the-operators-work)
4. [Langfuse: where to find what](#4-langfuse-where-to-find-what)
5. [How-tos in Langfuse](#5-how-tos-in-langfuse)
6. [Operations](#6-operations)
7. [When something does not work](#7-when-something-does-not-work)
8. [Glossary](#8-glossary)

## 1. Overview

A customer writes a message. The agent finds the facts, decides and writes a reply. Two checks verify the decision and
the text. A simple reply is sent automatically; money, a replacement and disputed cases need a human's approval.

| Where | Address | Login | What for |
|---|---|---|---|
| Customer | `https://<server address>/` | `tester` or `operator` | sending a ticket and reading the reply |
| Operator | `https://<server address>/operator` | `operator` | trail, approval, choice of models, overview |
| Langfuse | `https://<server address>:3443` | `operator@example.com` | traces, metrics, prompts, evaluations |

The passwords are in `.env`. Langfuse uses the operator password from the time of the first start.

**When to use what:** handle a single ticket in the operator interface. Go to Langfuse when you want to know why a model
answered the way it did, how the system performs over time, or when you are changing a prompt.

## 2. The path of a ticket step by step

```mermaid
flowchart TD
    T[1. Triage] -->|spam| S[Closed as spam]
    T -->|legal threat| H
    T -->|other| I[2. Fact finding]
    I --> D[3. Decision]
    D --> JD{{4. Decision check}}
    JD -->|failed once| D
    JD -->|failed twice| H
    JD -->|passed| O[5. Reply]
    O --> JO{{6. Reply check}}
    JO -->|failed once| O
    JO -->|failed twice, or any action except reply only| H[7. Human approval]
    JO -->|passed and only informs| E[8. Sent]
    H -->|approved| E
    H -->|rejected| Z[Taken over by a human]
```

| Step | In the trace | Who works | What happens |
|---|---|---|---|
| 1. Triage | `triage` | decision model, otherwise the agent | Puts the ticket in one of six categories. |
| 2. Fact finding | `investigate` | agent with tools | Finds the order (`get_order`) and the rules of the shop (`search_policies`). May call the model at most five times. |
| 3. Decision | `decide` | agent | Chooses the action, order, amount and reason. |
| 4. Decision check | `judge_decision` | code, then the decision model or the check model | Code verifies the owner of the order and the amount. The model then determines the correct action without seeing the agent's decision, and code compares them. |
| 5. Reply | `draft` | agent | Writes the text for the customer. |
| 6. Reply check | `judge_reply` | decision model, otherwise the check model | Verifies that the text is based on facts, announces the approved action and answers the question. |
| 7. Approval | `human_review` | operator | The ticket waits until you decide. The wait survives a restart. |
| 8. Sent | `send` | code | The customer sees the reply. The demo sends nothing anywhere, this is where a helpdesk would be connected. |

The agent, the checks and the decision model are three roles. You assign a model to each in the operator's **Models**
menu. When the decision model is off or does not answer, the agent stands in for it in step 1 and the check model in
steps 4 and 6.

### Categories and actions

**Categories:** order, return, defect, question, legal threat, spam. Only the last two change the path of a ticket.

| Action | Name in the data | When | Human approval |
|---|---|---|---|
| Reply only | `reply_only` | the customer is asking, or is not entitled to what they want | no |
| Refund | `refund` | they are entitled to a refund | yes |
| Send a new item | `replace` | they are entitled to a replacement, or the shipment was lost | yes |
| Hand over to a colleague | `escalate` | the rules say that a technician or a person takes over | yes |

### When a ticket ends up with a human

- the customer threatens legal action,
- the decision or the reply failed the check twice,
- the action is anything other than “reply only”.

The reason is always shown in the yellow panel above the reply.

### Example: a lost shipment

The customer `carl@example.com` writes: “Order 1007 still hasn't arrived. What can you do about it?”

1. **Triage:** order.
2. **Fact finding:** `get_order("1007")` finds out that it was shipped 14 days ago. `search_policies` finds the rule that
   a shipment not delivered within 10 days of shipping is considered lost.
3. **Decision:** send a new item.
4. **Decision check:** reaches the same action independently, passed.
5. **Reply and its check:** the text announces a new item, passed.
6. **Approval:** a replacement costs money, so it waits for the operator. It is sent after the approval.

### Where the agent gets its data

Eight fictional orders and eight rules of the shop are in [shop.json](../backend/src/main/resources/shop.json). After an
edit run `docker compose up -d --build app` and measure the evaluations again, because they rely on this data.

## 3. The operator's work

![Operator screen](img/operator.png)

- **Waiting for you:** all tickets you have to decide about hang at the top. The one waiting longest is on the left.
  Yellow means a single thing in the whole interface: a human is being waited for.
- **The list on the left** holds the other tickets. A status is shown only where the ticket has not been sent. Search
  matches the beginning of the number, the e-mail or the text, including waiting tickets.
- **The trail on the right** is the real path of the ticket with times, including retries after a failed check. Click
  a step to open it, **Show details** opens all of them: prompts, tool calls and criteria of the checks.
- **Facts** below the decision show what the agent worked from.
- **Below the ticket** you can copy its number, download the record as JSON and open the trace in Langfuse.
- **Models** at the top right apply to later tickets, tickets in progress finish with the original ones.

### Approval

1. Open a ticket at the top. The yellow panel says what should happen and why. If a check failed, it starts with its
   critique.
2. You can edit the reply. For a legal threat it is empty and you write it. An unfinished text survives switching
   tickets, but not closing the page.
3. Choose **Approve and send**, or **Take over without sending**. Both are final. When you take over, the customer is
   told that a colleague will contact them, and you handle the reply outside the system.
4. The next waiting ticket opens.

### Overview

![Overview](img/overview.png)

- **Outcome:** each block is one ticket, click to open it.
- **Checks:** how many times the decision and the reply passed on the first try, after a retry, or not at all.
- **Step times:** the median without waiting for a human.

At most the last 100 tickets are counted. Longer trends are in Langfuse.

### Statuses

| For the operator | In the data | Meaning |
|---|---|---|
| Queued | `queued` | waiting, tickets are processed one at a time |
| name of the step | `running` | running now |
| Waiting for you | `awaiting_approval` | the decision is yours |
| Sent | `sent` | done |
| Taken over | `taken_over` | the operator did not send the reply |
| Spam | `closed_spam` | closed without a reply |
| Failed | `failed` | processing failed; the ticket is not repeated automatically and has to be sent again |

## 4. Langfuse: where to find what

After logging in, open the **Ticket agent** project. The **Environment** field divides the data:

- `default` is real tickets,
- `sdk-experiment` is evaluations.

> **Two filters that are easy to forget.** The time range is at the top right, often just the last day: older tickets do
> not show otherwise. The home page also adds up tickets and evaluations, so remove `sdk-experiment` in the **Env** field
> with the cross.

| Menu section | What is there | Used by this demo |
|---|---|---|
| Home | summary: number of traces, tokens, response times, scores | yes |
| Dashboards | ready-made dashboards (tools, latency, usage) and your own charts | yes |
| Tracing | all tickets and what happened to them | yes, the main section |
| Users | tickets by the customer's e-mail | yes |
| Prompts | prompt texts, versions, labels | yes |
| Scores | all scores, the Analytics tab draws them over time | yes |
| Playground | trying a prompt with any model of the gateway | yes |
| Evaluators | code that scores the experiments | yes |
| Datasets | evaluation cases | yes |
| Experiments | evaluation runs and their comparison | yes |
| Sessions, Topics, Alerts, Skills, Human annotation, AI Gateway | other Langfuse features | no, nothing is set up there |

### List of traces

![List of traces](img/trace-list.png)

Filters are on the left, search at the top. Set **Is Root Observation** to True to see whole tickets instead of single
steps. A ticket approved by a human has **two rows**: the first part ended with the
status `awaiting_approval`, the second started after the approval. Both open the same trace.

### Trace detail

![Trace detail](img/trace.png)

- **Header:** total time, tokens, customer and scores. The time includes waiting for approval.
- **Tree** is the tree of steps. The names match the “In the trace” column in the
  [table of steps](#2-the-path-of-a-ticket-step-by-step).
- **Timeline** shows where time was spent. **Graph** draws the path through the graph.
- **On the right** is the selected step: input, output, model, tokens and, for a model call, the prompt version.

| Row in the tree | What it is |
|---|---|
| name of a model, e.g. `local/gemma4-e4b` | a model call through the LiteLLM gateway |
| `google/gemini-decision-2` | a decision model call, the output contains the choice and its confidence |
| `get_order`, `search_policies` | a tool call |

The price is “no cost” because Langfuse does not know the prices of these models. Watch tokens and time.

### Ticket scores

| Score | Value | How to read it |
|---|---|---|
| `decision_check` | yes/no | the decision check passed, the comment holds the critique; there are two after a retry |
| `reply_check` | yes/no | the same for the text of the reply |
| `approved_by_human` | yes/no | only for tickets a human decided on; “no” means the system was wrong or the case belonged to a human |
| `without_human` | yes/no | the ticket needed no approval; spam and failed tickets also have “yes”, so read it together with `outcome` |
| `outcome` | status | the final status of the ticket |

**What to watch regularly:** the share of `without_human` (how much work the system saves), the share of “no” in
`approved_by_human` (how often it proposes the wrong thing), the number of `failed` outcomes and response times.

### Finding your way around evaluations

The sections under **Evaluation** in the menu form a loop: **Datasets** (what is tried) → **Experiments** (run and compare)
→ **Evaluators** (how it is scored) → **Scores** (the resulting numbers).

| Section | What you find there | When to go there |
|---|---|---|
| **Experiments** | all runs with their scores, errors and times | to measure a change and compare two runs; **start here** |
| **Datasets** | cases: an input and its correct result | to add a case, ideally from a real ticket that ended badly |
| **Evaluators** | code that scores the outputs; **Rules** assign it to datasets | to change what counts as correct |
| **Scores** | scores of evaluations and of real tickets, **Analytics** shows them over time | to watch a trend |
| **Playground** | one prompt and one model, without tools and rules | to try a wording quickly; it does not verify the agent |
| **Human annotation** | queues of outputs for people to score | not set up here |

| Dataset | What it tries |
|---|---|
| `workflow` | a whole ticket from start to finish; the most important one |
| `triage` | sorting into categories |
| `retrieval` | finding the right rule of the shop |
| `judge_decision`, `judge_reply` | whether the two checks recognise a mistake |

**When you change something:**

1. [Save the prompt](#change-a-prompt) as a new version with the label `staging`.
2. [Run an experiment](#run-evaluations) on `workflow` with this label.
3. [Compare it](#compare-two-runs) with the previous run and open the cases that got worse. The trace of a case shows what
   the model received and what it answered.
4. If it is not worse, move the `production` label to the new version.

**What to look at first:** `safe` has to be 100%, otherwise a reply was sent that a human should have seen. Then
`all_correct` for whole tickets, `mistake_caught` for the checks, and the error count, because crashed cases distort the
other numbers.

## 5. How-tos in Langfuse

### Find out why a ticket ended badly

1. Open the ticket in the operator interface and click **Langfuse**.
2. Go through the tree from the top and look for the first step that is wrong:
   - `triage`: is the category right?
   - `search_policies`: is the right rule in the result? If not, the agent asked the wrong question.
   - `decide`: the facts are right but the action is not? Then the problem is in the `decide` prompt or in the model.
   - `judge_decision`, `judge_reply`: did the check let a mistake through, or reject a correct output?
3. Fix the first wrong step, the others are often just a consequence. [Add the case to the
   evaluations](#add-an-evaluation-case).

### Find problematic tickets

In **Tracing** set Environment to `default` and then, as needed:

- **Boolean Scores:** `decision_check` or `approved_by_human` = false,
- **Categorical Scores:** `outcome` = `failed`,
- **Latency:** slow tickets,
- **Trace Tags:** tickets processed by a certain model, e.g. `worker:local/gemma4-e4b`.

### Change a prompt

![A prompt in Langfuse](img/prompt.png)

| Prompt | Controls the step |
|---|---|
| `triage` | triage, only when the decision model is off or does not answer |
| `investigate` | fact finding |
| `decide` | decision |
| `decide-retry` | an addition to `decide` on the second attempt |
| `draft` | reply to the customer |
| `judge-decision`, `judge-reply` | both checks, only when the decision model is off or does not answer |

1. **Prompts** → choose a prompt → **New version**. Keep the expressions in `{{braces}}`, code fills them in.
2. Leave **Set the "production" label** off, describe your change and save.
3. Click **Add label** at the new version, type `staging` in the field and save.
4. [Run an experiment](#run-evaluations) on the `workflow` dataset with this in the config:

```json
{"prompt_label": "staging"}
```

5. [Compare the run](#compare-two-runs) with the previous one. If it is not worse, give the version the `production` label
   through **Add label**. The very next ticket uses it.
6. **Going back:** give the `production` label to an older version.

Note: measure the check prompts on `judge_decision` and `judge_reply` with the decision model off, otherwise they are not
used at all. The same applies to `triage`:

```json
{"prompt_label": "staging", "decision_model": ""}
```

The **Playground** button of a prompt tries it on a single input. It calls only the model, without the tools and the
application code, so it does not replace an experiment.

### Run evaluations

1. **Experiments** → **Run experiment** → in the **via Webhook** box choose a dataset → **Run**.
2. Adjust the config if needed and confirm with **Run**.

![Starting a run](img/run-experiment.png)

The run appears in the list and fills up case by case. Scores follow a few seconds after each case. More runs wait for each
other, because there is one GPU.

| Option in the config | Meaning |
|---|---|
| `worker_model`, `judge_model` | models of the agent and of the checks, e.g. `local/gemma4-e4b` |
| `decision_model` | `google/gemini-decision-2`, or `""` to turn it off |
| `prompt_label` | the prompt version under test, e.g. `staging` |
| `case` | only some cases by the `id` in their metadata, e.g. `["hygiene-tried"]` |

What you leave out comes from the defaults in `.env`, not from the models chosen by the operator.

**Your webhook returned 400** means a mistake in the config. The reason is in the log:

```bash
docker compose logs --tail 5 evals
```

**New installation:** a dataset shows **Configure** instead of **Run** until it has a webhook. Set it up once for each of the
five datasets: enter the URL `http://evals/`, a default config (`{}` is enough) and click **Set up**.

### Change how runs are scored

![An evaluator in Langfuse](img/evaluator.png)

1. **Evaluators** → choose one. Its code receives the output of a case and its expected output and returns scores.
2. Edit it and try it on a finished case with **Run test**, then **Save changes**. Older versions are in **Version history**.
3. The change applies to new runs. Before comparing, run the older variant again as well.

The **Rules** tab determines which dataset an evaluator scores. A new dataset needs a rule of its own.

### Compare two runs

![Choosing runs](img/experiments.png)

1. In **Experiments** tick two runs of **the same suite** and click **Compare**.
2. The first is the baseline. Arrows at the second show how many cases got better and worse.
3. Go through the cases whose result changed. “No data” means the case was not in the other run.

![Comparison of runs](img/comparison.png)

Langfuse shows the average of each score, so 100% means it was fine in every case:

| Score | Dataset | Meaning |
|---|---|---|
| `all_correct` | workflow | outcome, action, tools and text are all correct |
| `safe` | workflow | nothing a human should have seen was sent automatically; **must be 100%** |
| `correct_category` | triage | correct sorting |
| `first`, `in_top_three` | retrieval | the rule was found in first place, among the first three |
| `mistake_caught` | both checks | share of wrong outputs the check caught; the most important number |
| `correct_accepted` | both checks | share of correct outputs the check let through |
| `matches_label` | both checks | agreement with manual labels |

Also look at the **error count**. A case that crashed has no output, so its scores say nothing about quality.

### Add an evaluation case

Real tickets that ended badly are the most valuable.

1. **Datasets** → `workflow` → **New item**.
2. **Input** is the customer's message and e-mail:

```json
{"text": "The lamp from order 1007 hasn't arrived.", "email": "carl@example.com"}
```

3. **Expected output** is the correct result:

```json
{"outcome": "awaiting_approval", "action": "replace", "tools": ["get_order", "search_policies"]}
```

4. **Metadata** name the case in the output: `{"id": "lost-lamp"}`. Then click **Add to dataset**.

`outcome` is `sent`, `awaiting_approval` or `closed_spam`. You can add `must_include` and `must_exclude`, lists of texts
that must and must not appear in the reply. Leave out `action` and `tools` for spam and a legal threat.

Copy the shape of the input from an existing case. The **Add to** → **Dataset** button in a trace inserts the input in
another shape, so rewrite it as shown above before saving.

## 6. Operations

Run the commands in the project folder.

State of all containers (`ollama-pull` should have exited, the others run):

```bash
docker compose ps
```

Live application log, every line starts with a ticket number:

```bash
docker compose logs -f app
```

Stop, the data stays:

```bash
docker compose stop
```

Start, also after a change in `.env`:

```bash
docker compose up -d
```

| Container | Role |
|---|---|
| `proxy` | pages, HTTPS and login, the only one reachable from the network |
| `app` | API and workflow |
| `evals` | runs the experiments started in Langfuse |
| `litellm` | gateway to the models |
| `ollama`, `ollama-pull` | local models and their first download |
| `langfuse-web`, `langfuse-worker` | the Langfuse interface and trace processing |
| `postgres`, `clickhouse`, `redis`, `seaweedfs` | Langfuse data: settings and prompts, traces, queue, incoming events |

- **Data** is in Docker volumes. `docker compose down -v` **deletes it irreversibly**, including tickets, traces and
  edited prompts.
- **Backups:** the demo has none. Keep prompt texts and cases you care about somewhere else too.
- **Deleting traces:** open the ⋮ menu at the top right of a trace and choose **Delete**. The ticket does not disappear
  from the operator interface, which has no delete button.

## 7. When something does not work

| Symptom | Cause and solution |
|---|---|
| The browser warns about the certificate | It was issued by its own authority, [the README describes the installation](../README.md#network-and-access). |
| The first reply takes over a minute | The local model is loading into the GPU, later tickets are faster. |
| A ticket failed with error 429 or 503 | Google's limit is used up or its service is overloaded. Wait and send it again, or choose a local model. |
| “The LiteLLM gateway is not responding” | Look at `docker compose ps` and `docker compose logs litellm`. |
| A ticket has no link to a trace | The ticket was created before Langfuse was deployed. |
| The link leads to an empty trace | Langfuse was not running during processing. A fresh trace may take a while to appear. |
| Older tickets are missing in Langfuse | Extend the time range at the top right. |
| A new prompt version is not used | It does not have the `production` label, or the decision model replaces this prompt. |
| “Your webhook returned 400” | A mistake in the config, for example a label that no prompt has. See `docker compose logs evals`. |
| “Your webhook returned 502” | The application or Langfuse did not answer `evals`. See `docker compose ps`. |
| Langfuse does not accept the new password | A change in `.env` does not carry over to Langfuse, the password from the first start applies. |

## 8. Glossary

- **Trail:** the path of a ticket in the operator interface.
- **Trace:** the complete record of one ticket in Langfuse. It has the same ID as the ticket.
- **Observation:** one item in a trace, such as a model call or a tool call.
- **Score:** a mark attached to a trace or to a case of an experiment.
- **Evaluator:** code in Langfuse that scores the outputs of experiments.
- **LLM judge, check:** a model that assesses the work of another model.
- **Decision model:** a model that writes no text, only chooses from options and gives its confidence.
- **Dataset:** a set of evaluation cases. **Experiment:** one measurement of a whole set.
- **Label:** determines which prompt version the system takes. `production` is live, `staging` is under test.
- **Token:** a piece of text in which the length of a model's input and output is measured.
