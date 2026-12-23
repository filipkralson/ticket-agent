"""Connects Langfuse experiments with the application.

Everything about evaluations is in Langfuse: cases, evaluators, rules and results. Langfuse only cannot run the
application itself. “Run experiment” in a dataset therefore calls this service, which sends the cases through the
backend. Langfuse then scores the outputs. The config of a run is JSON and everything in it is optional:

{"worker_model": "…", "judge_model": "…", "decision_model": "", "prompt_label": "staging", "case": ["hygiene"]}

The files next to this one only fill an empty Langfuse on the first start.
"""

import json
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from queue import Queue

import httpx
from langfuse import Langfuse
from langfuse.api import NotFoundError
from opentelemetry import trace

HERE = Path(__file__).parent
PRODUCTION = "production"
OPTIONS = ("worker_model", "judge_model", "decision_model", "prompt_label", "case")
# dataset = step of the backend -> its description and evaluator
SUITES = {
    "triage": ("Sorting a ticket into a category", "triage"),
    "retrieval": ("Finding the right rule", "retrieval"),
    "judge_decision": ("Decision check against manual labels", "judge"),
    "judge_reply": ("Reply check against manual labels", "judge"),
    "workflow": ("A whole ticket from start to finish", "workflow"),
}

langfuse = Langfuse()
langfuse_api = httpx.Client(
    base_url=os.environ["LANGFUSE_BASE_URL"] + "/api/public",
    auth=(os.environ["LANGFUSE_PUBLIC_KEY"], os.environ["LANGFUSE_SECRET_KEY"]),
    timeout=30,
)
# A whole ticket with local models can take minutes.
backend = httpx.Client(base_url=os.environ["APP_URL"] + "/internal", timeout=1800)
# Runs wait for each other: there is one GPU.
queue: Queue[tuple] = Queue()


def call(client: httpx.Client, method: str, path: str, **request) -> dict | list:
    response = client.request(method, path, **request)
    if response.is_error:
        raise RuntimeError(f"{path} returned {response.status_code}: {response.text[:300]}")
    return response.json()


def run_case(name: str, case: dict, config: dict) -> dict:
    """Runs one case in the backend, which adds its model calls to the trace of this case."""
    span = trace.get_current_span()
    context = span.get_span_context()
    # By these attributes Langfuse knows that spans from the backend belong to the experiment too.
    shared = {
        key: value
        for key, value in (span.attributes or {}).items()
        if key.startswith(("langfuse.experiment.", "langfuse.trace.", "langfuse.environment"))
        and isinstance(value, str)
    }
    output = call(
        backend,
        "POST",
        f"/evaluate/{name}",
        json={
            "input": case,
            "models": {role: config[f"{role}_model"] for role in ("worker", "judge", "decision")},
            "prompt_label": config["prompt_label"],
            "trace": {
                "trace_id": format(context.trace_id, "032x"),
                "span_id": format(context.span_id, "016x"),
                "attributes": shared,
            },
        },
    )
    if name != "workflow":
        return output
    state = output["state"]
    return {
        "outcome": output["outcome"],
        "action": state.get("decision", {}).get("action"),
        "tools": state.get("tools_used", []),
        "reply": state.get("reply", ""),
    }


def used_models(name: str, config: dict) -> dict[str, str]:
    worker, judge, decision = (config[f"{role}_model"] for role in ("worker", "judge", "decision"))
    if name == "retrieval":
        return {"embeddings": "bge-m3"}
    if name == "workflow":
        return {"worker": worker, "judge": judge} | ({"decision": decision} if decision else {})
    if decision:
        return {"decision": decision}
    return {"worker": worker} if name == "triage" else {"judge": judge}


def run_experiment(name: str, items: list, config: dict, prompts: dict[str, int]) -> None:
    models = used_models(name, config)
    label = " + ".join(dict.fromkeys(models.values()))
    if config["prompt_label"] != PRODUCTION:
        label += f", prompts {config['prompt_label']}"
    if config["case"]:
        label += " (partial)"
    result = langfuse.run_experiment(
        name=name,
        run_name=f"{name} {time.strftime('%Y-%m-%d %H:%M:%S')} {label}",
        description=SUITES[name][0],
        data=items,
        task=lambda *, item, **_: run_case(name, item.input, config),
        max_concurrency=1,  # one GPU and the per-minute limits of the free tier
        metadata=models | {f"prompt {key}": f"v{version}" for key, version in prompts.items()},
    )
    langfuse.flush()
    print(f"{name}: {len(result.item_results)} of {len(items)} cases finished", flush=True)


def accept(request: dict) -> str:
    """Checks the config at once, so that Langfuse reports a mistake right after the click."""
    name, config = request.get("datasetName"), request.get("payload") or {}
    if name not in SUITES:
        raise ValueError(f"The application has no step for the dataset {name}.")
    if isinstance(config, str):  # Langfuse sends the config as text
        config = json.loads(config)
    if unknown := set(config) - set(OPTIONS):
        raise ValueError(f"Unknown options: {', '.join(sorted(unknown))}. Choose from: {', '.join(OPTIONS)}.")

    config = {"prompt_label": PRODUCTION, "case": []} | config
    settings = call(backend, "GET", "/settings", params={"label": config["prompt_label"]})
    config = {f"{role}_model": model for role, model in settings["models"].items()} | config
    known = settings["chat_models"]
    for model, choice in (
        (config["worker_model"], known),
        (config["judge_model"], known),
        (config["decision_model"], ["", *settings["decision_models"]]),
    ):
        if model not in choice:
            raise ValueError(f"Unknown model {model}. Choose from: {', '.join(filter(None, choice))}.")
    # A typo would otherwise silently measure production.
    if config["prompt_label"] != PRODUCTION and not settings["label_found"]:
        raise ValueError(f"No prompt has the label {config['prompt_label']}.")

    items = langfuse.get_dataset(name).items
    if config["case"]:
        items = [item for item in items if (item.metadata or {}).get("id", item.id) in config["case"]]
    if not items:
        raise ValueError(f"The dataset {name} has no such case.")
    queue.put((name, items, config, settings["prompts"]))
    return name


class Handler(BaseHTTPRequestHandler):
    def do_POST(self) -> None:
        try:
            request = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))))
            status, message = 202, f"Queued: {accept(request)}"
        except (ValueError, TypeError, AttributeError) as error:
            status, message = 400, str(error)
        except Exception as error:  # noqa: BLE001 - Langfuse has to receive an answer
            status, message = 502, str(error)
        print(message, flush=True)
        self.send_response(status)
        self.end_headers()
        self.wfile.write(message.encode())

    def log_request(self, *_) -> None:
        pass


def add_dataset(name: str, description: str) -> str:
    try:
        return langfuse.get_dataset(name).id
    except NotFoundError:
        dataset = langfuse.create_dataset(name=name, description=description)
    for number, line in enumerate((HERE / "data" / f"{name}.jsonl").read_text().splitlines(), 1):
        langfuse.create_dataset_item(dataset_name=name, id=f"{name}-{number:02}", **json.loads(line))
    return dataset.id


def fill_langfuse() -> None:
    """Adds what is missing in Langfuse. What is already there stays as it is."""
    call(backend, "POST", "/prompts")
    # The Playground and LLM evaluators in Langfuse use the same gateway as the application.
    models = call(backend, "GET", "/settings")["chat_models"]
    connection = {
        "provider": "litellm",
        "adapter": "openai",
        "baseURL": "http://litellm:4000/v1",
        "secretKey": os.environ["LITELLM_MASTER_KEY"],
        "customModels": models,
        "withDefaultModels": False,
    }
    call(langfuse_api, "PUT", "/llm-connections", json=connection)

    present = {e["name"]: e["id"] for e in call(langfuse_api, "GET", "/v2/evaluators", params={"limit": 100})["data"]}
    rules = {r["name"] for r in call(langfuse_api, "GET", "/v2/evaluation-rules", params={"limit": 100})["data"]}
    for name, (description, evaluator) in SUITES.items():
        dataset = add_dataset(name, description)
        if evaluator not in present:
            source = (HERE / "evaluators" / f"{evaluator}.ts").read_text()
            body = {"name": evaluator, "type": "code", "sourceCode": source, "sourceCodeLanguage": "TYPESCRIPT"}
            present[evaluator] = call(langfuse_api, "POST", "/v2/evaluators", json=body)["id"]
        if name not in rules:
            rule = {
                "name": name,
                "enabled": True,
                "filter": [
                    {"type": "stringOptions", "column": "datasetId", "operator": "any of", "value": [dataset]},
                    # only the whole case, not every step inside it
                    {"type": "boolean", "column": "isExperimentItemRootSpan", "operator": "=", "value": True},
                ],
                "evaluatorAssignments": [{"evaluatorId": present[evaluator]}],
            }
            call(langfuse_api, "POST", "/v2/evaluation-rules", json=rule)


def work() -> None:
    while True:
        run = queue.get()
        try:
            run_experiment(*run)
        except Exception as error:  # noqa: BLE001 - the next run must not be affected
            print(f"{run[0]} failed: {error}", flush=True)


def main() -> None:
    while True:
        try:
            fill_langfuse()
            break
        except Exception as error:  # noqa: BLE001 - after a start the others may not be ready yet
            print(f"Waiting for Langfuse and the backend: {error}", flush=True)
            time.sleep(5)
    threading.Thread(target=work, daemon=True).start()
    print("Ready for experiments", flush=True)
    # Langfuse only calls ports 80 and 443.
    ThreadingHTTPServer(("", 80), Handler).serve_forever()


if __name__ == "__main__":
    main()
