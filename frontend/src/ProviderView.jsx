import { useEffect, useState } from "react";
import { api } from "./api";
import { Assistant, Card, ClaimSubmit } from "./shared";

export default function ProviderView({ state }) {
  const { persona, flags, data, assistant } = state;
  return (
    <>
      <div className="welcome">
        <h1>Good morning, {persona.name}</h1>
        <span className="muted">{persona.clinicName} · {persona.state} · clinic tier: {persona.clinicTier}</span>
      </div>

      <Card title="Today's schedule" flag="telehealth-video-visits">
        <table className="table">
          <thead><tr><th>Time</th><th>Patient</th><th>Reason</th><th>Visit</th></tr></thead>
          <tbody>
            {data.schedule.map((s) => (
              <tr key={s.time}>
                <td>{s.time}</td><td>{s.patient}</td><td>{s.reason}</td>
                <td>
                  {flags.telehealth && s.videoCapable ? (
                    <button className="btn small accent">📹 Start video visit</button>
                  ) : (
                    <span className="muted small">In person</span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </Card>

      <PriorAuth persona={persona} enabled={flags.priorAuthV2} />

      <Card title="Claims and remittance" flag="claims-engine-v2">
        <p className="small muted">Submit a claim for today's visits. The engine that handles it is chosen by a flag.</p>
        <ClaimSubmit persona={persona.id} label="Submit claim for 8:30 AM visit" />
      </Card>

      <Assistant persona={persona.id} config={assistant} />
    </>
  );
}

// region prior-auth
function PriorAuth({ persona, enabled }) {
  const [service, setService] = useState("MRI, knee");
  const [result, setResult] = useState(null);

  useEffect(() => setResult(null), [persona.id, enabled]);

  const submit = async () => {
    const r = await api.priorAuth(persona.id, service);
    setResult({ ok: r.ok, ...r.data });
  };

  return (
    <Card title={enabled ? "Prior authorization 2.0" : "Prior authorization"} flag="prior-auth-workflow">
      {enabled ? (
        <div className="pa">
          <p className="small">Electronic prior auth with instant decisions when a request meets coverage criteria.</p>
          <div className="row">
            <select value={service} onChange={(e) => setService(e.target.value)}>
              <option>MRI, knee</option>
              <option>Physical therapy, 12 visits</option>
              <option>CT scan, abdomen</option>
              <option>Knee replacement surgery</option>
            </select>
            <button className="btn" onClick={submit}>Submit request</button>
          </div>
        </div>
      ) : (
        <div className="legacy">
          <p className="small">Download the prior authorization form, fill it in, and fax it to <strong>1-800-555-0142</strong>. Decisions take 5 to 7 business days.</p>
          <div className="row">
            <button className="btn ghost">📠 Download fax form (PDF)</button>
            <button className="btn ghost small" onClick={submit} title="Shows that the API enforces the flag too">Call the 2.0 API anyway</button>
          </div>
        </div>
      )}
      {result && (
        <div className={`result ${result.ok ? "ok" : "bad"}`}>
          {result.ok ? (
            <>
              <strong>{result.status}</strong> · <code>{result.id}</code> · {result.service}
              <div className="small">{result.turnaround}</div>
            </>
          ) : (
            <>HTTP 403: {result.error}</>
          )}
        </div>
      )}
    </Card>
  );
}
// endregion
