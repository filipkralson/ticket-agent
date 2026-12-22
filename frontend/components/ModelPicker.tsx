"use client";

import { ChevronDown } from "lucide-react";
import { useState } from "react";
import { api, message, type Models } from "@/lib/api";
import { usePoll } from "@/lib/usePoll";

const ROLES: { role: keyof Models; label: string }[] = [
  { role: "worker", label: "Agent" },
  { role: "judge", label: "Checks" },
  { role: "decision", label: "Triage and checks" },
];

export function ModelPicker({ models, onChange }: { models: Models; onChange: (models: Models) => void }) {
  const [offer, setOffer] = useState<{ chat: string[]; decision: string[] }>();
  const [error, setError] = useState("");

  usePoll(async () => {
    try {
      setOffer(await api<{ chat: string[]; decision: string[] }>("/api/operator/models"));
      setError("");
      return false;
    } catch (problem) {
      setError(message(problem));
    }
  }, "models");

  const names = (role: keyof Models) => (role === "decision" ? ["", ...(offer?.decision ?? [])] : offer?.chat ?? []);
  const missing = offer && ROLES.filter(({ role }) => !names(role).includes(models[role]));
  const remote = Object.values(models).some((name) => name.startsWith("google/"));

  async function choose(role: keyof Models, name: string) {
    try {
      onChange(await api<Models>("/api/operator/models", { ...models, [role]: name }, "PUT"));
      setError("");
    } catch (problem) {
      setError(message(problem));
    }
  }

  return (
    <div className="models">
      <button type="button" popoverTarget="models" className="models-button">
        Models <ChevronDown aria-hidden size={18} />
      </button>
      <div popover="auto" id="models" className="models-panel">
        {ROLES.map(({ role, label }) => (
          <div key={role}>
            <label htmlFor={role}>{label}</label>
            <select id={role} value={models[role]} disabled={!offer} onChange={(event) => choose(role, event.target.value)}>
              {[...new Set([models[role], ...names(role)])].map((name) => (
                <option key={name} value={name}>{name || "None, use the models above"}</option>
              ))}
            </select>
          </div>
        ))}
        {missing && missing.length > 0 && (
          <p className="error">No longer available: {missing.map(({ role }) => models[role]).join(", ")}. Choose another one.</p>
        )}
        {error && <p className="error" role="alert">{error}</p>}
      </div>
    </div>
  );
}
