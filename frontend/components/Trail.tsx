"use client";

import { Check, CornerLeftUp, X } from "lucide-react";
import { useState } from "react";
import type { LogEvent, Run, Step } from "@/lib/api";
import { ACTION, CATEGORY, clock, CRITERIA, euros, reason, seconds, STEP, STEPS } from "@/lib/words";

const verdictOf = (step: Step) => step.data.decision_verdict ?? step.data.reply_verdict;

function result({ node, data }: Step): string {
  const verdict = data.decision_verdict ?? data.reply_verdict;
  if (data.triage) return CATEGORY[data.triage.category];
  if (data.decision) {
    const refund = data.decision.action === "refund" ? ` (${euros(data.decision.refund_eur)})` : "";
    return `${ACTION[data.decision.action]}${refund}`;
  }
  if (verdict) return verdict.passed ? "" : reason(verdict.critique);
  if (node === "human_review") return data.status ? "Not sent, taken over by a human" : "Approved";
  return "";
}

function Event({ event }: { event: LogEvent }) {
  return (
    <li className={event.kind}>
      <time>{clock(event.at)}</time>
      {event.detail
        ? <details><summary>{event.text}</summary><pre tabIndex={0}>{event.detail}</pre></details>
        : <span>{event.text}</span>}
    </li>
  );
}

function Mark({ step, run }: { step: Step; run: Run }) {
  const verdict = verdictOf(step);
  if (step.seconds === null) {
    if (run.error) return <span className="mark bad"><X aria-hidden size={14} strokeWidth={3} /></span>;
    return <span className={`mark ${run.review ? "waiting" : "running"}`} />;
  }
  if (!verdict) return <span className="mark done" />;
  return verdict.passed
    ? <span className="mark ok"><Check aria-label="Passed" size={14} strokeWidth={3} /></span>
    : <span className="mark bad"><X aria-label="Failed" size={14} strokeWidth={3} /></span>;
}

function StepRow({ step, run, index, all }: { step: Step; run: Run; index: number; all: boolean }) {
  const [mine, setMine] = useState<boolean>();
  const running = step.seconds === null && !run.review && !run.error;
  const verdict = verdictOf(step);
  const extra = step.data.triage || step.events.length > 0 || (verdict && Object.keys(verdict.criteria).length > 0) || step.data.decision;
  const open = Boolean(extra) && (mine ?? (all || running));
  const again = !verdict && run.steps.slice(0, index).some((other) => other.node === step.node);
  const spent = step.seconds !== null ? (step.seconds > 0 ? seconds(step.seconds) : "") : run.error ? "failed" : run.review ? "waiting for you" : "in progress";
  const note = step.seconds === null ? "" : result(step);
  const head = (
    <>
      <span className="step-name">{STEP[step.node]}{again && <small><CornerLeftUp aria-hidden size={14} /> second attempt</small>}</span>
      <span className="step-time">{spent}</span>
      {note && <span className="step-note">{note}</span>}
    </>
  );
  return (
    <li>
      <Mark step={step} run={run} />
      {extra
        ? <button type="button" className="step-head" aria-expanded={open} onClick={() => setMine(!open)}>{head}</button>
        : <div className="step-head">{head}</div>}
      {open && (
        <div className="step-body">
          {step.data.triage && <p>{step.data.triage.reason}</p>}
          {step.data.decision && <p>{step.data.decision.reason}</p>}
          {verdict && (
            <ul className="criteria">
              {Object.entries(verdict.criteria).map(([key, ok]) => (
                <li key={key} className={ok ? "yes" : "no"}>
                  {ok ? <Check aria-label="Met:" size={16} /> : <X aria-label="Not met:" size={16} />} {CRITERIA[key] ?? key}
                </li>
              ))}
            </ul>
          )}
          {step.events.length > 0 && <ul className="events">{step.events.map((event, i) => <Event key={i} event={event} />)}</ul>}
        </div>
      )}
    </li>
  );
}

/** The real path of the ticket through the graph, including returns for a retry. */
export function Trail({ run }: { run: Run }) {
  const [all, setAll] = useState(false);
  const live = run.status === "running" || run.status === "queued";
  const last = run.steps.at(-1)?.node;
  const ahead = live ? STEPS.slice(last ? STEPS.indexOf(last) + 1 : 0).filter((node) => node !== "human_review") : [];
  return (
    <section className="trail" aria-labelledby="trail-title">
      <div className="trail-title">
        <h2 id="trail-title">Trail</h2>
        {run.steps.length > 0 && <button type="button" className="text" aria-pressed={all} onClick={() => setAll(!all)}>{all ? "Collapse" : "Show details"}</button>}
      </div>
      <ol key={String(all)}>
        {run.steps.map((step, index) => <StepRow key={index} step={step} run={run} index={index} all={all} />)}
        {ahead.map((node) => (
          <li key={node} className="ahead"><span className="mark" /><div className="step-head"><span className="step-name">{STEP[node]}</span></div></li>
        ))}
      </ol>
    </section>
  );
}
