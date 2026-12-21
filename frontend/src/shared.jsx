import { useEffect, useState } from "react";
import { api } from "./api";
import { FlagChip } from "./clientFlags";

export function Card({ title, flag, sdk, children, className = "" }) {
  return (
    <div className={`card ${className}`}>
      <div className="card-head">
        <h2>{title}</h2>
        {flag && <FlagChip flag={flag} sdk={sdk} />}
      </div>
      {children}
    </div>
  );
}

/** Submits a claim; the back end picks engine v1 or v2 from claims-engine-v2. */
export function ClaimSubmit({ persona, label, onSubmitted }) {
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState(null);
  const submit = async () => {
    setBusy(true);
    const r = await api.submitClaim(persona);
    setResult(r.data);
    setBusy(false);
    if (r.ok && r.data.ok) onSubmitted?.();
  };
  return (
    <div className="claim-submit">
      <button className="btn" onClick={submit} disabled={busy}>
        {busy ? "Submitting…" : label}
      </button>
      {result && (
        <div className={`result ${result.ok ? "ok" : "bad"}`}>
          <div>
            <strong>{result.ok ? result.decision : "Error"}</strong> · {result.engine} · {result.latencyMs} ms
          </div>
          <div className="small">{result.message}</div>
        </div>
      )}
    </div>
  );
}

const SUGGESTIONS = ["Is an MRI covered?", "How much of my deductible is left?", "Are video visits covered?", "What do prescriptions cost?"];

/** Benefits assistant: model, prompt and on/off come from the benefits-assistant AI Config. */
export function Assistant({ persona, config }) {
  const [question, setQuestion] = useState("");
  const [thread, setThread] = useState([]);
  const [busy, setBusy] = useState(false);

  useEffect(() => setThread([]), [persona]);

  const ask = async (text) => {
    const qText = (text ?? question).trim();
    if (!qText) return;
    setBusy(true);
    setQuestion("");
    const r = await api.ask(persona, qText);
    setThread((t) => [...t, { q: qText, a: r.data, rated: null }]);
    setBusy(false);
  };

  // Thumbs up/down: AI Config feedback, plus the assistant-helpful metric for the experiment.
  const rate = async (index, helpful) => {
    setThread((t) => t.map((m, i) => (i === index ? { ...m, rated: helpful } : m)));
    await api.feedback(persona, helpful);
  };

  return (
    <Card title="Benefits assistant" flag="benefits-assistant" sdk="ai">
      {!config.enabled ? (
        <div className="empty">
          The assistant is turned off for you right now. <span className="muted">(AI Config disabled or not targeted)</span>
        </div>
      ) : (
        <>
          <div className="ai-meta">
            <span className="pill">Model: {config.model || "?"}</span>
            {config.provider && <span className="pill">Provider: {config.provider}</span>}
            {config.maxTokens != null && <span className="pill">max_tokens: {String(config.maxTokens)}</span>}
          </div>
          {config.systemPrompt && (
            <details className="prompt">
              <summary>System prompt from the AI Config</summary>
              <pre>{config.systemPrompt}</pre>
            </details>
          )}
          <div className="thread">
            {thread.map((m, i) => (
              <div key={i} className="turn">
                <div className="bubble user">{m.q}</div>
                <div className="bubble bot">
                  {m.a.enabled ? m.a.text : "The assistant was switched off."}
                  {m.a.enabled && (
                    <div className="tiny muted feedback">
                      {m.a.config.model} · {m.a.latencyMs} ms · ~{m.a.tokens} tokens (simulated response)
                      {m.rated === null ? (
                        <span className="thumbs">
                          Helpful?
                          <button className="thumb" onClick={() => rate(i, true)} title="Helpful">👍</button>
                          <button className="thumb" onClick={() => rate(i, false)} title="Not helpful">👎</button>
                        </span>
                      ) : (
                        <span className="thumbs">{m.rated ? "👍 Thanks!" : "👎 Thanks for the feedback"}</span>
                      )}
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
          <div className="suggestions">
            {SUGGESTIONS.map((s) => (
              <button key={s} className="chip" onClick={() => ask(s)} disabled={busy}>
                {s}
              </button>
            ))}
          </div>
          <form
            className="ask"
            onSubmit={(e) => {
              e.preventDefault();
              ask();
            }}
          >
            <input value={question} onChange={(e) => setQuestion(e.target.value)} placeholder="Ask about your coverage…" />
            <button className="btn" disabled={busy}>
              {busy ? "…" : "Ask"}
            </button>
          </form>
        </>
      )}
    </Card>
  );
}
