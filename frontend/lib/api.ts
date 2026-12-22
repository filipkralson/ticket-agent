export type Status = "queued" | "running" | "awaiting_approval" | "sent" | "taken_over" | "closed_spam" | "failed";
export type Action = "reply_only" | "refund" | "replace" | "escalate";
export type Models = { worker: string; judge: string; decision: string };

export type Verdict = { passed: boolean; critique: string; criteria: Record<string, boolean> };
export type Decision = { reason: string; action: Action; order_id: string | null; refund_eur: number };

export type StepData = {
  triage?: { category: string; reason: string };
  evidence?: string;
  tools_used?: string[];
  decision?: Decision;
  decision_verdict?: Verdict;
  reply?: string;
  reply_verdict?: Verdict;
  status?: Status;
};
export type LogEvent = { kind: string; text: string; detail?: string; at: number };
export type Step = { node: string; started: number; seconds: number | null; data: StepData; events: LogEvent[] };

export type Run = {
  id: string;
  email: string;
  text: string;
  created: number;
  status: Status;
  current: string | null;
  steps: Step[];
  review: { why: string; reply: string | null } | null;
  reply: string | null;
  models: Models;
  traced?: boolean;
  error?: string;
};

export type Summary = Pick<Run, "id" | "email" | "text" | "created" | "status" | "current"> & {
  category: string | null;
  action: Action | null;
  refund_eur: number | null;
  waiting_since: number | null;
};

export type Desk = { models: Models; langfuse_url: string | null; now: number; tickets: Summary[]; waiting: Summary[] };

export type Outcome = "automatic" | "approved" | "taken_over" | "spam" | "failed";
export type Stats = {
  langfuse_url: string | null;
  tickets: { id: string; text: string; created: number; outcome: Outcome }[];
  checks: Record<"judge_decision" | "judge_reply", { first_try: number; after_retry: number; failed: number }>;
  median_seconds: Record<string, number>;
  median_total: number | null;
};

export type Demo = { accounts: Record<string, string[]>; examples: { label: string; email: string; text: string }[] };

export async function api<T>(path: string, body?: unknown, method = "POST"): Promise<T> {
  let response: Response;
  try {
    response = await fetch(path, body === undefined ? undefined : {
      method,
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
  } catch {
    throw new Error(`The server is not responding. ${body === undefined ? "Still trying." : "Try again."}`);
  }
  const data = await response.json().catch(() => null);
  if (!response.ok || data === null) {
    throw new Error(typeof data?.detail === "string" ? data.detail : `The server returned error ${response.status}. Try again in a moment.`);
  }
  return data as T;
}

export const message = (error: unknown) => (error instanceof Error ? error.message : String(error));
