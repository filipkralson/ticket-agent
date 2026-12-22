import type { Action, Outcome, Run, Status, Summary } from "./api";

export const STEPS = ["triage", "investigate", "decide", "judge_decision", "draft", "judge_reply", "human_review", "send"];

export const STEP: Record<string, string> = {
  triage: "Triage",
  investigate: "Fact finding",
  decide: "Decision",
  judge_decision: "Decision check",
  draft: "Reply",
  judge_reply: "Reply check",
  human_review: "Human approval",
  send: "Sent",
  close_spam: "Closed as spam",
};

export const DOING: Record<string, string> = {
  triage: "The agent is sorting the ticket",
  investigate: "The agent is finding facts",
  decide: "The agent is deciding",
  judge_decision: "The decision is being checked",
  draft: "The agent is writing a reply",
  judge_reply: "The reply is being checked",
};

export const STATUS: Record<Status, string> = {
  queued: "Queued",
  running: "In progress",
  awaiting_approval: "Waiting for you",
  sent: "Sent",
  taken_over: "Taken over",
  closed_spam: "Spam",
  failed: "Failed",
};

export const CATEGORY: Record<string, string> = {
  order: "Order",
  return: "Return",
  defect: "Defect",
  question: "Question",
  legal_threat: "Legal threat",
  spam: "Spam",
};

export const ACTION: Record<Action, string> = {
  reply_only: "Reply only",
  refund: "Refund",
  replace: "Send a new item",
  escalate: "Hand over to a colleague",
};

export const CRITERIA: Record<string, string> = {
  same_action: "Same action as the independent check",
  confident: "Confident enough",
  grounded: "Supported by facts",
  on_topic: "On topic",
  matches_decision: "Matches the decision",
};

export const OUTCOME: Record<Outcome, string> = {
  automatic: "Sent automatically",
  approved: "Sent after approval",
  taken_over: "Taken over",
  spam: "Spam",
  failed: "Failed",
};

// British English: day before month and a 24-hour clock.
const LOCALE = "en-GB";

export const shortId = (id: string) => id.slice(0, 8);
export const euros = (value: number) => `€${value.toLocaleString(LOCALE)}`;
export const seconds = (value: number) =>
  value < 120 ? `${value.toLocaleString(LOCALE)} s` : value < 7200 ? `${Math.round(value / 60)} min` : `${Math.round(value / 3600)} h`;
export const time = (at: number) => new Date(at * 1000).toLocaleTimeString(LOCALE, { hour: "2-digit", minute: "2-digit" });
export const clock = (at: number) => new Date(at * 1000).toLocaleTimeString(LOCALE);
export const dateTime = (at: number) =>
  new Date(at * 1000).toDateString() === new Date().toDateString() ? time(at) : new Date(at * 1000).toLocaleString(LOCALE, { day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" });

export const plural = (count: number, one: string, many: string) => `${count.toLocaleString(LOCALE)} ${count === 1 ? one : many}`;

export function waited(since: number, now: number) {
  const minutes = Math.floor(Math.max(0, now - since) / 60);
  if (minutes < 60) return `${minutes} min`;
  const hours = Math.floor(minutes / 60);
  return hours < 24 ? `${hours} h` : plural(Math.floor(hours / 24), "day", "days");
}

/** What the human has to decide about a waiting ticket. */
export function question(ticket: Pick<Summary, "category" | "action" | "refund_eur">) {
  if (ticket.category === "legal_threat") return "Legal threat";
  if (ticket.action === "refund") return `Refund ${euros(ticket.refund_eur ?? 0)}`;
  if (ticket.action === "reply_only") return "Uncertain reply";
  return ticket.action ? ACTION[ticket.action] : "Human decision";
}

/** The server writes reasons for the model, with action names from the data in quotes, e.g. “replace”. */
export const reason = (why: string) => why
  .replace(/“(reply_only|refund|replace|escalate)”/g, (_, name) => `“${ACTION[name as Action]}”`)
  .replace("the FACTS", "the facts");

export const latest = <K extends keyof Run["steps"][number]["data"]>(run: Run, key: K) =>
  run.steps.findLast((step) => step.data[key] != null)?.data[key];
