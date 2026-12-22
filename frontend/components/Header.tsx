import Link from "next/link";
import type { ReactNode } from "react";

export function Header({ page, langfuse, children }: { page: "tickets" | "overview"; langfuse?: string | null; children?: ReactNode }) {
  return (
    <header className="bar">
      <strong>Ticket agent</strong>
      <nav aria-label="Main">
        <Link href="/operator" aria-current={page === "tickets" ? "page" : undefined}>Tickets</Link>
        <Link href="/operator/overview" aria-current={page === "overview" ? "page" : undefined}>Overview</Link>
        {langfuse && <a href={langfuse} target="_blank" rel="noreferrer">Langfuse</a>}
        <a href="/" target="_blank">Write a ticket</a>
      </nav>
      {children}
    </header>
  );
}
