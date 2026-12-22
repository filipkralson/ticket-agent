"use client";

import Link from "next/link";
import { useState } from "react";
import { api, message, type Outcome, type Stats } from "@/lib/api";
import { usePoll } from "@/lib/usePoll";
import { dateTime, OUTCOME, plural, seconds, STEP, STEPS } from "@/lib/words";
import { Header } from "./Header";

const CHECKS = [["judge_decision", "Decision"], ["judge_reply", "Reply"]] as const;

export function Overview() {
  const [stats, setStats] = useState<Stats>();
  const [error, setError] = useState("");
  usePoll(async () => {
    try {
      setStats(await api<Stats>("/api/operator/stats"));
      setError("");
    } catch (problem) {
      setError(message(problem));
    }
  }, "");

  return (
    <>
      <Header page="overview" langfuse={stats?.langfuse_url} />
      {error && <p className="notice error" role="alert">{error}</p>}
      <main className="overview">{stats && (stats.tickets.length ? <Numbers stats={stats} /> : (
        <header><h1>Nothing to count yet</h1><p>Numbers appear once the first ticket is closed. <a href="/" target="_blank">Write a ticket</a></p></header>
      ))}</main>
    </>
  );
}

function Numbers({ stats }: { stats: Stats }) {
  const { tickets, checks, median_seconds: medians, median_total: total } = stats;
  const alone = tickets.filter((ticket) => ticket.outcome === "automatic" || ticket.outcome === "spam").length;
  const slowest = Math.max(...Object.values(medians), 0.1);
  return (
    <>
      <header>
        <h1>{alone === 0 ? "No ticket has been handled without a human yet" : `${alone} of ${plural(tickets.length, "ticket", "tickets")} handled without a human`}</h1>
        <p className="soft">Since {dateTime(tickets.at(-1)!.created)}{tickets.length >= 100 ? ", last 100" : ""}</p>
      </header>

      <section className="outcomes" aria-labelledby="outcomes">
        <h2 id="outcomes">Outcome</h2>
        <dl>
          {(Object.keys(OUTCOME) as Outcome[]).map((outcome) => {
            const group = tickets.filter((ticket) => ticket.outcome === outcome);
            return group.length > 0 && (
              <div key={outcome} className={outcome}>
                <dt>{OUTCOME[outcome]}</dt>
                <dd>
                  <b>{group.length}</b>
                  <span className="units">
                    {group.map((ticket) => (
                      <Link key={ticket.id} href={`/operator#${ticket.id}`} prefetch={false} aria-label={ticket.text}><span className="tip">{ticket.text}</span></Link>
                    ))}
                  </span>
                </dd>
              </div>
            );
          })}
        </dl>
      </section>

      <section aria-labelledby="checks">
        <h2 id="checks">Checks</h2>
        <table>
          <thead><tr><td /><th scope="col">First try</th><th scope="col">After a retry</th><th scope="col">Failed</th></tr></thead>
          <tbody>
            {CHECKS.map(([node, name]) => (
              <tr key={node}><th scope="row">{name}</th><td>{checks[node].first_try}</td><td>{checks[node].after_retry}</td><td>{checks[node].failed}</td></tr>
            ))}
          </tbody>
        </table>
        {stats.langfuse_url && <p><a href={`${stats.langfuse_url}/experiments`} target="_blank" rel="noreferrer">Evaluations in Langfuse</a></p>}
      </section>

      <section aria-labelledby="times">
        <h2 id="times">Step times</h2>
        <p className="soft">Median{total === null ? "" : `, whole ticket ${seconds(total)}`}, without waiting for a human</p>
        <ul className="times">
          {STEPS.filter((node) => medians[node] !== undefined).map((node) => (
            <li key={node}><span>{STEP[node]}</span><span className="track"><span style={{ width: `${(medians[node] / slowest) * 85}%` }} /><b>{seconds(medians[node])}</b></span></li>
          ))}
        </ul>
      </section>
    </>
  );
}
