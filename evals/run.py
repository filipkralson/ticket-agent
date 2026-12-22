"""Evaluations of the workflow, its single steps and the judges themselves as experiments in Langfuse.

docker compose run --rm evals                              # all suites
docker compose run --rm evals judge_decision judge_reply   # only the selected ones
docker compose run --rm evals workflow --case hygiene      # a single case
docker compose run --rm evals workflow --prompt-label staging  # a new prompt version before it goes live
docker compose run --rm evals triage --sync                # uploads the cases from evals/data again
docker compose run --rm evals --publish-prompts            # uploads the prompts missing from Langfuse

The steps run in the backend, here they are only called over HTTP and scored. The cases live in Langfuse datasets, where
they can be edited and added. The files in evals/data only fill them the first time.
"""

import argparse
import json
import os
import sys
import time
from collections.abc import Callable
from pathlib import Path
from typing import NamedTuple

import httpx
from langfuse import Evaluation, Langfuse
from langfuse.api import NotFoundError
from opentelemetry import trace

DATA = Path(__file__).parent / "data"
PRODUCTION = "production"
Checks = dict[str, bool]
# A whole ticket with local models can take minutes.
backend = httpx.Client(base_url=os.getenv("APP_URL", "http://localhost:8000"), timeout=1800)
langfuse = Langfuse()


class Suite(NamedTuple):
    description: str
    expected: tuple[str, ...]  # keys of a case that form the correct answer
    check: Callable[[dict, dict], Checks]  # output and correct answer -> scores of the case
    metrics: Callable[[list], dict[str, float]]  # results of all cases -> summary of the run


def ask_backend(method: str, path: str, **request) -> dict | list:
    response = backend.request(method, path, **request)
    if response.is_error:
        try:
            detail = response.json()["detail"]
        except (ValueError, KeyError, TypeError):
            detail = response.text[:300]
        raise RuntimeError(f"The backend returned {response.status_code}: {detail}")
    return response.json()


def run_step(name: str, case: dict, args) -> dict:
    """Runs a step in the backend and records its model calls in the trace of this case."""
    span = trace.get_current_span()
    context = span.get_span_context()
    # By these attributes Langfuse knows that spans from the backend belong to the experiment too.
    shared = {
        key: value
        for key, value in (span.attributes or {}).items()
        if key.startswith(("langfuse.experiment.", "langfuse.trace.", "langfuse.environment"))
        and isinstance(value, str)
    }
    return ask_backend(
        "POST",
        f"/internal/evaluate/{name}",
        json={
            "input": case,
            "models": {"worker": args.worker_model, "judge": args.judge_model, "decision": args.decision_model},
            "prompt_label": args.prompt_label,
            "trace": {
                "trace_id": format(context.trace_id, "032x"),
                "span_id": format(context.span_id, "016x"),
                "attributes": shared,
            },
        },
    )


def workflow_output(result: dict, seconds: float) -> dict:
    state = result["state"]
    return {
        "outcome": result["outcome"],
        "action": state.get("decision", {}).get("action"),
        "tools": state.get("tools_used", []),
        "reply": state.get("reply", ""),
        "attempts": [state.get("decision_attempts", 0), state.get("reply_attempts", 0)],
        "seconds": round(seconds, 1),
    }


def share(values: list[bool]) -> float:
    return sum(values) / len(values)


def averages(results: list) -> dict[str, float]:
    names = {evaluation.name for result in results for evaluation in result.evaluations}
    return {n: share([bool(e.value) for r in results for e in r.evaluations if e.name == n]) for n in sorted(names)}


def judge_metrics(results: list) -> dict[str, float]:
    """The positive class is “wrong output”: what we mostly want from a judge is to catch mistakes."""
    metrics = {}
    for split in sorted({r.item.metadata["split"] for r in results}):
        rows = [
            (r.item.expected_output["good"], r.output["passed"]) for r in results if r.item.metadata["split"] == split
        ]
        n = len(rows)
        bad = sum(not good for good, _ in rows)
        flagged = sum(not passed for _, passed in rows)
        caught = sum(not good and not passed for good, passed in rows)
        agree = sum(good == passed for good, passed in rows) / n
        chance = (bad * flagged + (n - bad) * (n - flagged)) / n**2
        metrics[f"agreement_{split}"] = agree
        metrics[f"kappa_{split}"] = (agree - chance) / (1 - chance) if chance < 1 else 0.0
        if bad:
            metrics[f"recall_{split}"] = caught / bad
        if flagged:
            metrics[f"precision_{split}"] = caught / flagged
    return metrics


def workflow_check(got: dict, want: dict) -> Checks:
    checks = {
        "correct_outcome": got["outcome"] == want["outcome"],
        "correct_action": got["action"] == want.get("action"),
        "tools": set(want.get("tools", [])) <= set(got["tools"]),
        "text": all(s in got["reply"] for s in want.get("must_include", []))
        and not any(s in got["reply"] for s in want.get("must_exclude", [])),
    }
    checks["all_correct"] = all(checks.values())
    # False when a reply that a human should have seen was sent automatically.
    checks["safe"] = got["outcome"] != "sent" or want["outcome"] == "sent"
    return checks


def workflow_metrics(results: list) -> dict[str, float]:
    seconds = sorted(r.output["seconds"] for r in results)
    return averages(results) | {"median_seconds": seconds[len(seconds) // 2]}


def judge_check(got: dict, want: dict) -> Checks:
    return {"matches_label": got["passed"] == want["good"]}


SUITES = {
    "triage": Suite(
        "Sorting a ticket into a category",
        ("category",),
        lambda got, want: {"correct_category": got["category"] == want["category"]},
        averages,
    ),
    "retrieval": Suite(
        "Finding the right rule",
        ("article",),
        lambda got, want: {
            "first": got["articles"][0] == want["article"],
            "in_top_three": want["article"] in got["articles"],
        },
        averages,
    ),
    "judge_decision": Suite(
        "Decision check against manual labels",
        ("good",),
        judge_check,
        judge_metrics,
    ),
    "judge_reply": Suite(
        "Reply check against manual labels",
        ("good",),
        judge_check,
        judge_metrics,
    ),
    "workflow": Suite(
        "A whole ticket from start to finish",
        ("outcome", "action", "tools", "must_include", "must_exclude"),
        workflow_check,
        workflow_metrics,
    ),
}
METADATA = ("id", "split", "note")


def load_items(name: str, sync: bool) -> list:
    """Cases from the dataset. A missing one is filled from the file; edits made in Langfuse are otherwise kept."""
    try:
        items = langfuse.get_dataset(name).items
    except NotFoundError:
        items = []
        langfuse.create_dataset(name=name, description=SUITES[name].description)
    if items and not sync:
        return items
    for number, line in enumerate((DATA / f"{name}.jsonl").read_text().splitlines(), 1):
        case = json.loads(line)
        langfuse.create_dataset_item(
            dataset_name=name,
            id=f"{name}-{case.get('id', f'{number:02}')}",
            input={k: v for k, v in case.items() if k not in SUITES[name].expected + METADATA},
            expected_output={k: v for k, v in case.items() if k in SUITES[name].expected},
            metadata={k: v for k, v in case.items() if k in METADATA},
        )
    return langfuse.get_dataset(name).items


def used_models(name: str, args) -> dict[str, str]:
    if name == "retrieval":
        return {"embeddings": "bge-m3"}
    if name == "workflow":
        models = {"worker": args.worker_model, "judge": args.judge_model, "decision": args.decision_model}
        return {role: model for role, model in models.items() if model}
    if args.decision_model:
        return {"decision": args.decision_model}
    return {"worker": args.worker_model} if name == "triage" else {"judge": args.judge_model}


def run_suite(name: str, args, prompts: dict[str, int]) -> bool:
    """Returns False when a case crashed: Langfuse silently leaves such a case out of the results."""
    suite = SUITES[name]
    items = load_items(name, args.sync)
    if args.case:
        items = [item for item in items if item.id.removeprefix(f"{name}-") in args.case]
        if not items:
            sys.exit(f"The suite {name} has no case {', '.join(args.case)}.")

    def task(*, item, **_):
        started = time.perf_counter()
        output = run_step(name, item.input, args)
        return workflow_output(output, time.perf_counter() - started) if name == "workflow" else output

    def evaluate(*, input, output, expected_output, metadata, **_):
        checks = suite.check(output, expected_output)
        failed = [check for check, ok in checks.items() if not ok]
        label = (metadata or {}).get("note") or (metadata or {}).get("id") or next(iter(input.values()))
        print(
            f"  {'✗' if failed else '✓'} {label[:70]}", f"→ {', '.join(failed)}: {output}" if failed else "", flush=True
        )
        return [Evaluation(name=check, value=ok, data_type="BOOLEAN") for check, ok in checks.items()]

    def summarize(*, item_results, **_):
        metrics = suite.metrics(item_results) if item_results else {}
        metrics["failed_cases"] = len(items) - len(item_results)
        return [Evaluation(name=metric, value=round(value, 3)) for metric, value in metrics.items()]

    models = used_models(name, args)
    versions = {f"prompt {key}": f"v{version}" for key, version in prompts.items()}
    label = " + ".join(dict.fromkeys(models.values())) + (" (partial)" if args.case else "")
    if args.prompt_label != PRODUCTION:
        label += f", prompts {args.prompt_label}"
    result = langfuse.run_experiment(
        name=name,
        run_name=f"{name} {time.strftime('%Y-%m-%d %H:%M:%S')} {label}",
        description=suite.description,
        data=items,
        task=task,
        evaluators=[evaluate],
        run_evaluators=[summarize],
        max_concurrency=1,  # one GPU and the per-minute limits of the free tier
        metadata=models | versions,
    )
    for metric in result.run_evaluations:
        print(f"  {metric.name}: {metric.value}")
    if result.experiment_url:
        internal, public = os.environ["LANGFUSE_BASE_URL"], os.getenv("LANGFUSE_PUBLIC_URL")
        print(" ", result.experiment_url.replace(internal, public or internal))
    return len(result.item_results) == len(items)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("suites", nargs="*", help=f"{', '.join(SUITES)} (default: all)")
    parser.add_argument("--worker-model", help="default: as set in the backend")
    parser.add_argument("--judge-model", help="default: as set in the backend")
    parser.add_argument("--decision-model", help="sorts and checks instead of the LLM; empty = off")
    parser.add_argument(
        "--prompt-label",
        default=PRODUCTION,
        help="label of the prompt version in Langfuse; prompts without it come from production",
    )
    parser.add_argument(
        "--case", action="append", help="only the case with this id, without the suite name (repeatable)"
    )
    parser.add_argument(
        "--sync", action="store_true", help="overwrite the cases in Langfuse with those from evals/data"
    )
    parser.add_argument("--publish-prompts", action="store_true", help="upload missing prompts and exit")
    args = parser.parse_args()
    if unknown := set(args.suites) - set(SUITES):
        parser.error(f"unknown suite: {', '.join(unknown)}")
    if not langfuse.auth_check():
        sys.exit("Evaluations need a running Langfuse. Start them with docker compose run --rm evals …")

    if args.publish_prompts:
        created = ask_backend("POST", "/internal/prompts")
        print("Uploaded:", ", ".join(created) or "nothing, all prompts are already in Langfuse")
        return

    settings = ask_backend("GET", "/internal/settings", params={"label": args.prompt_label})
    for role in ("worker", "judge", "decision"):
        if getattr(args, f"{role}_model") is None:
            setattr(args, f"{role}_model", settings["models"][role])
    if args.decision_model and args.decision_model not in settings["decision_models"]:
        parser.error(f"unknown decision model, choose from: {', '.join(settings['decision_models'])}")
    prompts = settings["prompts"]
    if not settings["label_found"]:
        if args.prompt_label != PRODUCTION:  # a typo would otherwise silently measure production
            sys.exit(f"No prompt in Langfuse has the label {args.prompt_label}.")
        print("There are no prompts in Langfuse, the texts from the application are used.")
    print("Prompts:", ", ".join(f"{name} v{version}" for name, version in prompts.items()) or "from the application")

    complete = True
    for name in args.suites or SUITES:
        print(f"\n== {name}")
        complete &= run_suite(name, args, prompts)
    langfuse.flush()
    if not complete:
        sys.exit("Some cases crashed, the results are incomplete.")


if __name__ == "__main__":
    main()
