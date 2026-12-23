# Architecture

How the system is put together, what talks to what and what happens after a click. The steps of a ticket are explained in
[the guide](guide.md#2-the-path-of-a-ticket-step-by-step), the layers of the backend in
[the README](../README.md#backend).

## Components

The container level (C2) of the [C4 model](https://c4model.com). Blue is this system, grey are other systems. Only `proxy` is reachable from the network.

![Containers: the proxy passes requests to the app, which calls models through LiteLLM and Ollama and sends traces to Langfuse](diagrams/c2-containers.svg)

- **Ticket text leaves the server only** through `litellm` to Google AI, and only with a `google/` model or the decision
  model turned on.
- **Langfuse is not needed to handle a ticket.** When it is down, the agent uses the last loaded prompts and the trace is
  missing.
- **`ollama-pull`** is not in the diagram: it downloads the models on the first start and exits.

### Inside Langfuse

![Containers of Langfuse: web stores events, the worker processes them into ClickHouse](diagrams/c2-langfuse.svg)

A trace is first stored as raw events and processed by the worker, so it appears a few seconds late. The web then reads
finished traces from ClickHouse.

## What happens with a ticket

```mermaid
sequenceDiagram
    actor C as Customer
    participant A as app
    participant M as Models
    participant L as Langfuse
    actor O as Operator

    C->>A: message and e-mail
    A-->>C: ticket number
    Note over C,A: the page asks for the status every second

    A->>M: triage
    alt spam
        A->>A: close without a reply
    else legal threat
        A->>O: waits for a human
    else other tickets
        A->>M: fact finding
        M->>A: calls tools: order and rules of the shop
        loop at most 2 attempts
            A->>M: decision
            A->>M: decision check
        end
        opt the decision passed
            loop at most 2 attempts
                A->>M: reply
                A->>M: reply check
            end
        end
        alt information only and both checks passed
            A-->>C: reply sent automatically
        else money, replacement or a failed check
            A->>O: waits for a human
        end
    end

    opt waiting for a human
        O->>A: approve, edit or take over
        A-->>C: reply, unless the operator took it over
    end
    A--)L: trace and scores, in the background
```

The state is saved to SQLite after every step, so a ticket continues where it stopped even after a restart. Whether a human
must see a ticket is decided by code in [Routing.java](../backend/src/main/java/ticketagent/domain/Routing.java), not by a
model.

## What happens in an evaluation

```mermaid
sequenceDiagram
    actor O as Operator
    participant L as Langfuse
    participant E as evals
    participant A as app
    participant M as Models

    O->>L: Run experiment on a dataset
    L->>E: dataset name and config
    E->>A: are the models and the prompt label valid?
    E->>L: load the cases
    E-->>L: accepted, or an error at once
    loop each case
        E->>A: input of the case
        A->>M: the same steps as for a real ticket
        A--)L: trace of the steps
        A-->>E: output
        E--)L: output joined to the experiment
        L->>L: the evaluator scores the output
    end
    O->>L: compare with an earlier run
```

`evals` is a bridge: Langfuse holds the cases, the scoring code and the results, but it cannot run the agent. No ticket is
created for a case, so evaluations do not show up among the operator's tickets.

## Technologies

### Application

| | Technology | Role here | Why |
|---|---|---|---|
| <img src="img/icons/java.svg" width="36" alt=""> | **Java 25** | language of the backend | types and tests guard the rules for money |
| <img src="img/icons/spring.svg" width="36" alt=""> | **Spring Boot, Spring AI** | API, model and tool calls | one interface for chat, tools and embeddings |
| <img src="img/icons/langgraph.svg" width="36" alt=""> | **LangGraph4j** | workflow as a state graph | branches, retries and a pause for a human |
| <img src="img/icons/sqlite.svg" width="36" alt=""> | **SQLite** | tickets and workflow state | a single file, no database server |
| <img src="img/icons/nextjs.svg" width="36" alt=""> | **Next.js** | pages for the customer and the operator | built into static files, no Node at runtime |
| <img src="img/icons/react.svg" width="36" alt=""> | **React** | components of the pages | live progress without reloading |
| <img src="img/icons/python.svg" width="36" alt=""> | **Python** | the `evals` bridge | its Langfuse library supports experiments, the Java one does not |

### Models

| | Technology | Role here | Why |
|---|---|---|---|
| <img src="img/icons/litellm.svg" width="36" alt=""> | **LiteLLM** | gateway to all chat models | switching between local and Google without code changes |
| <img src="img/icons/ollama.svg" width="36" alt=""> | **Ollama** | runs local models | data stays on the server |
| <img src="img/icons/gemma.svg" width="36" alt=""> | **Gemma 4** | local agent and checks | fits into 6 GB of GPU memory |
| <img src="img/icons/baai.svg" width="36" alt=""> | **bge-m3** | embeddings for searching the rules | finds a rule by meaning, not by words |
| <img src="img/icons/gemini.svg" width="36" alt=""> | **Gemini** | optional cloud models and the decision model | the decision model answers within half a second |
| <img src="img/icons/nvidia.svg" width="36" alt=""> | **NVIDIA runtime** | GPU inside the container | the local model fits on the card whole |

### Observability and evaluations

| | Technology | Role here | Why |
|---|---|---|---|
| <img src="img/icons/langfuse.svg" width="36" alt=""> | **Langfuse** | traces, prompts, datasets, evaluators, experiments | one place to see, change and measure the agent |
| <img src="img/icons/opentelemetry.svg" width="36" alt=""> | **OpenTelemetry** | sends traces from the backend | a standard, not tied to Langfuse |
| <img src="img/icons/postgresql.svg" width="36" alt=""> | **PostgreSQL** | prompts, datasets, accounts | required by Langfuse |
| <img src="img/icons/clickhouse.svg" width="36" alt=""> | **ClickHouse** | traces and scores | required by Langfuse, fast summaries |
| <img src="img/icons/redis.svg" width="36" alt=""> | **Redis** | queue between web and worker | required by Langfuse |
| <img src="img/icons/seaweedfs.svg" width="36" alt=""> | **SeaweedFS** | storage of incoming events | S3 interface that Langfuse requires, open source |

### Operation

| | Technology | Role here | Why |
|---|---|---|---|
| <img src="img/icons/docker.svg" width="36" alt=""> | **Docker Compose** | runs everything | one command, nothing else to install |
| <img src="img/icons/caddy.svg" width="36" alt=""> | **Caddy** | HTTPS, login, static pages | certificates without manual work |

Exact versions are in [docker-compose.yml](../docker-compose.yml), [langfuse.yml](../deploy/langfuse.yml),
[pom.xml](../backend/pom.xml) and [package.json](../frontend/package.json). The logos belong to their owners.

## Where the data is

| Data | Volume | Sent out of the server |
|---|---|---|
| tickets, workflow state, choice of models | `tickets` | no |
| downloaded models | `ollama` | no |
| prompts, datasets, evaluators, accounts | `langfuse-postgres` | no |
| traces and scores, including ticket texts | `langfuse-clickhouse`, `langfuse-seaweedfs` | no |
| ticket text and facts during processing | not stored by the gateway | only to Google AI, when such a model is chosen |

`docker compose down -v` deletes all volumes.

## Editing the diagrams

The sequence diagrams are Mermaid directly in this file. The component diagrams are drawn by
[c2.py](diagrams/c2.py), after editing it run:

```bash
python3 docs/diagrams/c2.py
```
