"use client";

import { type FormEvent, useEffect, useRef, useState } from "react";
import { api, type Demo, message, type Status } from "@/lib/api";
import { usePoll } from "@/lib/usePoll";
import { shortId } from "@/lib/words";

const STATES: Record<Status, [title: string, note: string]> = {
  queued: ["We have your message", "It is waiting for its turn."],
  running: ["We are working on your message", "Usually takes less than a minute."],
  awaiting_approval: ["Our colleague is finishing the reply", "It will appear here as soon as they confirm it."],
  sent: ["Reply from support", ""],
  taken_over: ["Our colleague has taken over your message", "They will contact you directly by e-mail."],
  closed_spam: ["We closed your message", "It looks like advertising. If it is about a purchase, send it again with the order number."],
  failed: ["Your message could not be processed", "Try sending it again."],
};
const OPEN: Status[] = ["queued", "running", "awaiting_approval"];

export function Customer() {
  const [demo, setDemo] = useState<Demo>();
  const [email, setEmail] = useState("");
  const [text, setText] = useState("");
  const [ticket, setTicket] = useState(""); // also in the URL, so the reply survives a page reload
  const [answer, setAnswer] = useState<{ id: string; status: Status; reply: string | null }>();
  const [sending, setSending] = useState(false);
  const [error, setError] = useState("");
  const field = useRef<HTMLTextAreaElement>(null);
  const result = useRef<HTMLElement>(null);

  useEffect(() => {
    setTicket(location.hash.slice(1));
  }, []);

  usePoll(async () => {
    try {
      const data = await api<Demo>("/api/demo");
      setDemo(data);
      setEmail(Object.keys(data.accounts)[0]);
      setError("");
      return false;
    } catch (problem) {
      setError(message(problem));
    }
  }, "demo");

  usePoll(async () => {
    if (!ticket) return false;
    try {
      const data = await api<{ status: Status; reply: string | null }>(`/api/tickets/${encodeURIComponent(ticket)}`);
      setAnswer({ id: ticket, ...data });
      setError("");
      return OPEN.includes(data.status);
    } catch (problem) {
      setError(message(problem));
    }
  }, ticket);

  async function send(event: FormEvent) {
    event.preventDefault();
    setSending(true);
    try {
      const { id } = await api<{ id: string }>("/api/tickets", { email, text });
      history.replaceState(null, "", `#${id}`);
      setError("");
      setAnswer({ id, status: "queued", reply: null });
      setTicket(id);
      requestAnimationFrame(() => result.current?.scrollIntoView({ block: "nearest" }));
    } catch (problem) {
      setError(message(problem));
    }
    setSending(false);
  }

  const shown = answer?.id === ticket ? answer : undefined;
  return (
    <>
      <header className="bar"><strong>Customer support</strong><span>Demo online shop</span></header>
      <section className="pass examples" aria-labelledby="examples">
        <div className="pass-title"><h2 id="examples">Examples</h2></div>
        <ul className="dockets">
          {demo?.examples.map((example) => (
            <li key={example.label}>
              <button type="button" className="docket" aria-current={example.text === text && example.email === email} onClick={() => {
                setEmail(example.email);
                setText(example.text);
                field.current?.focus();
              }}>
                <b>{example.label}</b>
              </button>
            </li>
          ))}
        </ul>
      </section>
      <main className="customer">
        <form onSubmit={send}>
          <h1>Tell us what is going on with your order</h1>
          <label htmlFor="account">Customer</label>
          <select id="account" value={email} disabled={!demo} onChange={(event) => setEmail(event.target.value)}>
            {Object.keys(demo?.accounts ?? {}).map((account) => <option key={account}>{account}</option>)}
          </select>
          <p className="soft">{demo && email ? `Orders: ${demo.accounts[email].join(", ")}` : " "}</p>
          <label htmlFor="text">Message</label>
          <textarea id="text" ref={field} required maxLength={2000} value={text} onChange={(event) => setText(event.target.value)} />
          <div className="actions"><button className="primary" disabled={sending || !demo}>Send message</button></div>
          {error && <p className="error" role="alert">{error}</p>}
        </form>
        <section ref={result} className={shown && `answer ${shown.status}`} aria-live="polite">
          {shown && (
            <>
              <h2>{STATES[shown.status][0]}</h2>
              <p className="reply">{STATES[shown.status][1] || shown.reply}</p>
              <p className="soft">Ticket number {shortId(shown.id)}</p>
            </>
          )}
        </section>
      </main>
    </>
  );
}
