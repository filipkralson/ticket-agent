import type { Summary } from "@/lib/api";
import { plural, question, waited } from "@/lib/words";

/** The pass of a restaurant kitchen: tickets that do not leave without a human. */
export function Pass({ tickets, now, selected, onOpen }: { tickets?: Summary[]; now: number; selected: string; onOpen: (id: string) => void }) {
  if (!tickets) return <section className="pass unknown" aria-label="Waiting for you" aria-busy="true" />;
  return (
    <section className={`pass ${tickets.length ? "" : "clear"}`} aria-labelledby="pass-title">
      <div className="pass-title">
        <h2 id="pass-title">{tickets.length ? "Waiting for you" : "Nothing waiting"}</h2>
        {tickets.length > 3 && <p>{plural(tickets.length, "ticket", "tickets")}</p>}
      </div>
      {tickets.length > 0 && (
        <ul className="dockets">
          {tickets.map((ticket) => (
            <li key={ticket.id} className={now - ticket.waiting_since! < 4 ? "arriving" : undefined}>
              <button type="button" className="docket" aria-current={ticket.id === selected} onClick={() => onOpen(ticket.id)}>
                <b>{question(ticket)}</b>
                <span className="docket-text">{ticket.text}</span>
                <span className="docket-meta">{now - ticket.waiting_since! >= 60 && waited(ticket.waiting_since!, now)}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
