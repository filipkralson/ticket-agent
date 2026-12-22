"use client";

import { X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { api, type Desk as DeskData, message, type Run } from "@/lib/api";
import { usePoll } from "@/lib/usePoll";
import { shortId, STATUS, STEP, time } from "@/lib/words";
import { Header } from "./Header";
import { ModelPicker } from "./ModelPicker";
import { Pass } from "./Pass";
import { Ticket } from "./Ticket";
import { Trail } from "./Trail";

export function Desk() {
  const [desk, setDesk] = useState<DeskData>();
  const [run, setRun] = useState<Run>();
  const [selected, setSelected] = useState("");
  const [query, setQuery] = useState("");
  const [drafts, setDrafts] = useState<Record<string, string>>({}); // an unfinished reply survives switching tickets
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [listOpen, setListOpen] = useState(false);
  const answered = useRef(""); // after a decision the focus belongs to the next ticket's heading

  useEffect(() => {
    const read = () => setSelected(location.hash.slice(1));
    read();
    addEventListener("hashchange", read);
    return () => removeEventListener("hashchange", read);
  }, []);

  useEffect(() => {
    if (!notice) return;
    const timer = setTimeout(setNotice, 6000, "");
    return () => clearTimeout(timer);
  }, [notice]);

  function open(id: string) {
    history.replaceState(null, "", `#${id}`);
    setSelected(id);
    setListOpen(false);
    setNotice("");
  }

  usePoll(async () => {
    try {
      const data = await api<DeskData>(`/api/operator/tickets?q=${encodeURIComponent(query)}`);
      setDesk(data);
      const id = location.hash.slice(1) || data.waiting[0]?.id || data.tickets[0]?.id;
      if (id) {
        const detail = await api<Run>(`/api/operator/tickets/${encodeURIComponent(id)}`);
        if (!location.hash) open(id);
        if (location.hash.slice(1) === id) setRun(detail);
      }
      setError("");
    } catch (problem) {
      setError(message(problem));
    }
  }, `${query}|${selected}`);

  function reviewed(id: string, approved: boolean) {
    setDrafts(({ [id]: _, ...rest }) => rest);
    const next = desk?.waiting.find((ticket) => ticket.id !== id);
    if (next) open(next.id);
    answered.current = id;
    setNotice(`Ticket ${shortId(id)} ${approved ? "sent" : "taken over"}.`);
  }

  // Waiting tickets hang on the pass, the list would show them twice.
  const listed = desk?.tickets.filter((ticket) => query || ticket.status !== "awaiting_approval") ?? [];
  const shown = run?.id === selected ? run : undefined;
  useEffect(() => {
    const title = document.querySelector<HTMLElement>(".ticket h1");
    if (!shown || !title) return;
    if (answered.current && !(shown.id === answered.current && shown.review)) {
      answered.current = "";
      title.focus();
    }
  // eslint-disable-next-line react-hooks/exhaustive-deps -- only when the ticket or its status changes, not on every poll
  }, [shown?.id, shown?.status]);
  useEffect(() => {
    const ticket = document.querySelector(".ticket");
    if (ticket && ticket.getBoundingClientRect().top < 0) ticket.scrollIntoView();
  }, [shown?.id]); // only on opening: a status change must not pull the reader away from the trail
  return (
    <>
      <Header page="tickets" langfuse={desk?.langfuse_url}>
        {desk && <ModelPicker models={desk.models} onChange={(models) => setDesk({ ...desk, models })} />}
      </Header>
      <Pass tickets={desk?.waiting} now={desk?.now ?? 0} selected={selected} onOpen={open} />
      <div className="toast" role="status">
        {notice && <>{notice}<button type="button" aria-label="Close" onClick={() => setNotice("")}><X aria-hidden size={18} /></button></>}
      </div>
      {error && <p className="notice error" role="alert">{error}</p>}
      <main className="desk">
        <nav className={`queue ${listOpen ? "open" : ""}`} aria-label="All tickets">
          <form role="search" onSubmit={(event) => {
            event.preventDefault();
            if (desk?.tickets[0]) open(desk.tickets[0].id);
          }}>
            <input aria-label="Search tickets" type="search" autoComplete="off" placeholder="Search" value={query}
              onFocus={() => setListOpen(true)} onChange={(event) => setQuery(event.target.value)} />
            <button type="button" className="list-toggle" aria-expanded={listOpen} onClick={() => setListOpen(!listOpen)}>
              {listOpen ? "Hide list" : "All tickets"}
            </button>
          </form>
          <ul>
            {listed.map((ticket) => (
              <li key={ticket.id}>
                <button type="button" aria-current={ticket.id === selected} onClick={() => open(ticket.id)}>
                  <span className="queue-text">{ticket.text}</span>
                  <time>{time(ticket.created)}</time>
                  {ticket.status !== "sent" && (
                    <span className={`state ${ticket.status}`}>
                      {ticket.status === "running" && ticket.current ? STEP[ticket.current] : STATUS[ticket.status]}
                    </span>
                  )}
                </button>
              </li>
            ))}
          </ul>
          {desk && query && !listed.length && <p className="soft empty">Nothing found. Search covers the number, e-mail and text.</p>}
        </nav>
        {shown ? (
          <>
            <Ticket key={shown.id} run={shown} langfuse={desk?.langfuse_url ?? null} draft={drafts[shown.id]}
              onDraft={(text) => setDrafts({ ...drafts, [shown.id]: text })} onDone={(approved) => reviewed(shown.id, approved)} />
            <Trail key={`trail-${shown.id}`} run={shown} />
          </>
        ) : desk && !desk.tickets.length && !query && !selected ? (
          <article className="ticket blank">
            <h1>No tickets yet</h1>
            <p><a href="/" target="_blank">Write the first ticket</a></p>
          </article>
        ) : <article className="ticket loading" aria-busy={!error}>{!error && <><span /><span /><span /></>}</article>}
      </main>
    </>
  );
}
