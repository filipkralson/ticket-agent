"use client";

import { Check, Copy, Download, ExternalLink } from "lucide-react";
import { useState } from "react";
import { api, message, type Run } from "@/lib/api";
import { dateTime, DOING, latest, question, reason, shortId } from "@/lib/words";

const sentence = (text: string) => text.charAt(0).toUpperCase() + text.slice(1);

function Identity({ run, langfuse }: { run: Run; langfuse: string | null }) {
  const [copied, setCopied] = useState(false);
  async function copy() {
    try {
      await navigator.clipboard.writeText(run.id);
      setCopied(true);
      setTimeout(setCopied, 2000, false);
    } catch { /* without clipboard permission the number stays on the page */ }
  }
  return (
    <div className="identity">
      <button type="button" className="text" onClick={copy} title={run.id}>
        {copied ? <Check aria-hidden size={16} /> : <Copy aria-hidden size={16} />}
        <span aria-live="polite">{copied ? "Copied" : `Ticket ${shortId(run.id)}`}</span>
      </button>
      <a href={`/api/operator/tickets/${run.id}`} download={`ticket-${shortId(run.id)}.json`}><Download aria-hidden size={16} /> Download</a>
      {run.traced && langfuse && <a href={`${langfuse}/traces/${run.id}`} target="_blank" rel="noreferrer"><ExternalLink aria-hidden size={16} /> Langfuse</a>}
    </div>
  );
}

function Review({ run, draft, onDraft, onDone }: { run: Run; draft?: string; onDraft: (text: string) => void; onDone: (approved: boolean) => void }) {
  const [error, setError] = useState("");
  const [sending, setSending] = useState(false);
  const decision = latest(run, "decision");
  const triage = latest(run, "triage");
  const legal = triage?.category === "legal_threat";
  const checked = latest(run, "decision_verdict")?.passed && latest(run, "reply_verdict")?.passed;
  const reply = draft ?? run.review?.reply ?? "";

  async function answer(approved: boolean) {
    setSending(true);
    try {
      await api(`/api/operator/tickets/${run.id}/review`, { approved, reply });
      onDone(approved);
    } catch (problem) {
      setError(message(problem));
      setSending(false);
    }
  }

  return (
    <section className="review" aria-labelledby="review-title">
      <h2 id="review-title">{legal
        ? "Legal threat"
        : decision?.action === "reply_only" ? "Send the reply?" : `${question({ category: triage?.category ?? null, action: decision?.action ?? null, refund_eur: decision?.refund_eur ?? null })}?`}</h2>
      {checked && decision
        ? <p>{decision.reason}</p>
        : <>
            {!legal && <p className="why">{sentence(reason(run.review!.why))}</p>}
            {decision && <p>{decision.reason}</p>}
          </>}
      <label htmlFor="reply">Reply</label>
      <textarea id="reply" value={reply} maxLength={4000} placeholder="Write a reply to the customer" onChange={(event) => onDraft(event.target.value)} />
      <div className="actions">
        <button type="button" className="primary" disabled={sending || !reply.trim()} onClick={(event) => event.detail < 2 && answer(true)}>Approve and send</button>
        <button type="button" disabled={sending} onClick={(event) => event.detail < 2 && answer(false)}>Take over without sending</button>
      </div>
      {error && <p className="error" role="alert">{error}</p>}
    </section>
  );
}

function Outcome({ run }: { run: Run }) {
  if (run.status === "failed") {
    return <section className="outcome failed"><h2>Processing failed</h2><p>Send the ticket again.</p><details><summary>Details</summary><pre tabIndex={0}>{run.error}</pre></details></section>;
  }
  if (run.status === "running" || run.status === "queued") {
    return (
      <section className="outcome live" aria-live="polite">
        <h2>{run.status === "queued" ? "Waiting in the queue" : DOING[run.current ?? ""] ?? "Finishing"}</h2>
      </section>
    );
  }
  if (run.status === "taken_over") {
    return <section className="outcome"><h2>Taken over by a human</h2><p>The customer knows that a colleague will contact them.</p></section>;
  }
  if (run.status === "closed_spam") return <section className="outcome"><h2>Closed as spam</h2></section>;
  return (
    <section className="outcome">
      <h2>{run.steps.some((step) => step.node === "human_review") ? "Sent after approval" : "Sent automatically"}</h2>
      <p className="reply">{run.reply}</p>
    </section>
  );
}

export function Ticket(props: { run: Run; langfuse: string | null; draft?: string; onDraft: (text: string) => void; onDone: (approved: boolean) => void }) {
  const { run, langfuse } = props;
  const facts = latest(run, "evidence")?.split("\n").filter(Boolean);
  return (
    <article className="ticket">
      <header>
        <h1 tabIndex={-1} className={run.text.length > 140 ? "long" : undefined}>{run.text}</h1>
        <p className="soft">{run.email}, {dateTime(run.created)}</p>
      </header>
      {run.review ? <Review {...props} /> : <Outcome run={run} />}
      {facts && (
        <details className="facts">
          <summary>Facts</summary>
          <ul>{facts.map((fact) => <li key={fact}>{fact}</li>)}</ul>
        </details>
      )}
      <footer>
        <Identity run={run} langfuse={langfuse} />
      </footer>
    </article>
  );
}
