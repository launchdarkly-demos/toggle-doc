import { Component, useCallback, useEffect, useRef, useState } from "react";
import { LDObserve } from "@launchdarkly/observability";
import { api } from "./api";
import { ClientFlagsProvider, EnrollmentBanner, ENROLLMENT_FLAG, useEnrollmentBanner } from "./clientFlags";
import PatientView from "./PatientView";
import ProviderView from "./ProviderView";

export default function App() {
  const [config, setConfig] = useState(null);
  const [personaId, setPersonaId] = useState("maria-lopez");
  const [state, setState] = useState(null);
  const [changes, setChanges] = useState([]);
  const [flash, setFlash] = useState(0);
  const [refreshKey, setRefreshKey] = useState(0);
  const personaRef = useRef(personaId);
  personaRef.current = personaId;

  useEffect(() => {
    api.config().then((r) => setConfig(r.data));
  }, []);

  const load = useCallback(async (id = personaRef.current) => {
    const r = await api.state(id);
    if (r.ok && id === personaRef.current) setState(r.data);
  }, []);

  useEffect(() => {
    setState(null);
    load(personaId);
  }, [personaId, load]);

  const noteChange = useCallback((keys, sdk) => {
    const time = new Date().toLocaleTimeString();
    setChanges((c) => [...keys.map((k) => ({ key: k, sdk, time })), ...c].slice(0, 12));
    setFlash((n) => n + 1);
  }, []);

  // Server-side flag changes arrive over SSE from the Java SDK's flag tracker.
  useEffect(() => {
    const es = new EventSource("/api/events");
    es.addEventListener("flag-change", (e) => {
      noteChange([e.data], "java");
      load();
      setRefreshKey((k) => k + 1);
    });
    return () => es.close();
  }, [load, noteChange]);

  const onClientChange = useCallback((keys) => noteChange(keys, "react"), [noteChange]);

  if (!config) return <div className="loading">Loading Toggle Doc…</div>;
  const persona = config.personas.find((p) => p.id === personaId);
  // Right after a persona switch, `state` still holds the previous persona's data for one render.
  // Only render data that belongs to the selected persona: a patient's data has no schedule,
  // and a provider's has no plan, so mixing them crashes the view.
  const current = state && state.persona.id === personaId ? state : null;

  return (
    <ClientFlagsProvider clientSideID={config.clientSideId} context={current?.context} onFlagChange={onClientChange}>
      <Header config={config} persona={persona} />
      <DemoBar config={config} personas={config.personas} personaId={personaId} onPersona={setPersonaId} />
      <EnrollmentBanner />
      <main className="layout">
        <section className="portal">
          <ErrorBoundary key={personaId}>
            {!current ? (
              <div className="card">Loading…</div>
            ) : current.persona.provider ? (
              <ProviderView state={current} refreshKey={refreshKey} />
            ) : (
              <PatientView state={current} refreshKey={refreshKey} reload={load} />
            )}
          </ErrorBoundary>
        </section>
        <Hood state={current} changes={changes} flash={flash} clientEnabled={!!config.clientSideId} />
      </main>
    </ClientFlagsProvider>
  );
}

// A rendering error in one view shows a message instead of blanking the whole page.
class ErrorBoundary extends Component {
  state = { error: null };
  static getDerivedStateFromError(error) {
    return { error };
  }
  // Sent to LaunchDarkly observability, linked to this session's replay and the flags it evaluated.
  componentDidCatch(error) {
    LDObserve.recordError(error, "Portal view crashed", { component: "ErrorBoundary" });
  }
  render() {
    if (this.state.error) {
      return (
        <div className="card result bad">
          Something went wrong rendering this view: {String(this.state.error.message || this.state.error)}
        </div>
      );
    }
    return this.props.children;
  }
}

function Header({ config, persona }) {
  return (
    <header className="header">
      <div className="brand">
        <span className="logo">🩺</span>
        <div>
          <div className="brand-name">Toggle Doc</div>
          <div className="brand-sub">{persona.provider ? "Provider portal" : "Member portal"}</div>
        </div>
      </div>
      <div className="header-right">
        <span className={`status ${config.connected ? "on" : "off"}`}>
          {config.connected ? "● LaunchDarkly connected" : config.offline ? "● Offline: in-code fallbacks" : "● Connecting…"}
        </span>
        <div className="avatar" title={persona.name}>{persona.name.replace("Dr. ", "").split(" ").map((s) => s[0]).join("")}</div>
      </div>
    </header>
  );
}

function DemoBar({ personas, personaId, onPersona }) {
  const [stats, setStats] = useState(null);

  useEffect(() => {
    api.demo().then((r) => setStats(r.data));
    const t = setInterval(() => api.demo().then((r) => setStats(r.data)), 2000);
    return () => clearInterval(t);
  }, []);

  const toggle = async (key) => {
    const r = await api.setDemo({ [key]: !stats?.[key] });
    setStats(r.data);
  };
  const rate = (e, n) => (n ? `${((e / n) * 100).toFixed(1)}%` : "–");

  return (
    <div className="demobar">
      <div className="personas">
        {personas.map((p) => (
          <button key={p.id} className={`persona ${p.id === personaId ? "active" : ""}`} onClick={() => onPersona(p.id)}>
            <span className="persona-name">{p.name}</span>
            <span className="persona-blurb">{p.blurb}</span>
          </button>
        ))}
      </div>
      <div className="controls">
        <label className="switch">
          <input type="checkbox" checked={!!stats?.traffic} onChange={() => toggle("traffic")} />
          <span>Simulated traffic</span>
        </label>
        <label className="switch danger">
          <input type="checkbox" checked={!!stats?.claimsBug} onChange={() => toggle("claimsBug")} />
          <span>Inject claims v2 bug</span>
        </label>
        <label className="switch danger">
          <input type="checkbox" checked={!!stats?.migrationDrift} onChange={() => toggle("migrationDrift")} />
          <span>Drift cloud claims store</span>
        </label>
        {stats && (
          <span className="stats">
            v1 {stats.v1Requests} req · {rate(stats.v1Errors, stats.v1Requests)} err &nbsp;|&nbsp; v2 {stats.v2Requests} req ·{" "}
            {rate(stats.v2Errors, stats.v2Requests)} err &nbsp;|&nbsp; funnel {stats.bookingViews} → {stats.bookingStarts} →{" "}
            {stats.bookings} booked &nbsp;|&nbsp; assistant{" "}
            {stats.assistantQuestions ? `${((stats.assistantHelpful / stats.assistantQuestions) * 100).toFixed(0)}% helpful` : "–"}
            &nbsp;|&nbsp; migration {stats.migrationLegacyReads} legacy / {stats.migrationCloudReads} cloud reads ·{" "}
            {stats.migrationConsistent + stats.migrationInconsistent
              ? `${((stats.migrationConsistent / (stats.migrationConsistent + stats.migrationInconsistent)) * 100).toFixed(0)}% consistent`
              : "no compares yet"}
          </span>
        )}
      </div>
    </div>
  );
}

function Hood({ state, changes, flash, clientEnabled }) {
  const banner = useEnrollmentBanner();
  return (
    <aside className="hood">
      <div key={flash} className={`card hood-card ${flash ? "flash" : ""}`}>
        <h3>Under the hood</h3>
        <p className="muted small">Each flag evaluated for this persona, and why it got that value.</p>
        <table className="evals">
          <tbody>
            {state?.evaluations.map((e) => (
              <tr key={e.key}>
                <td>
                  <code>{e.key}</code>
                  <span className={`sdk ${e.sdk}`}>{e.sdk === "java-ai" ? "Java AI SDK" : "Java SDK"}</span>
                </td>
                <td className="val">{String(e.value)}</td>
                <td className="reason">{e.reason}</td>
              </tr>
            ))}
            <tr>
              <td>
                <code>{ENROLLMENT_FLAG}</code>
                <span className="sdk react">React SDK</span>
              </td>
              <td className="val">{clientEnabled ? (banner ? (banner.enabled ? "enabled" : "hidden") : "–") : "–"}</td>
              <td className="reason">{clientEnabled ? "evaluated in the browser" : "no client-side ID set"}</td>
            </tr>
          </tbody>
        </table>
      </div>

      <div className="card">
        <h3>Context sent to LaunchDarkly</h3>
        <p className="muted small"><code>name</code> is private: used for targeting, never stored. No clinical data is ever sent.</p>
        <pre className="context">{state ? JSON.stringify(state.context, null, 2) : ""}</pre>
      </div>

      <div className="card">
        <h3>Live flag changes</h3>
        {changes.length === 0 ? (
          <p className="muted small">Change a flag in LaunchDarkly: it shows up here and the portal updates without a refresh.</p>
        ) : (
          <ul className="changes">
            {changes.map((c, i) => (
              <li key={i}>
                <span className="muted">{c.time}</span> <code>{c.key}</code> <span className={`sdk ${c.sdk}`}>{c.sdk === "react" ? "React SDK" : "Java SDK"}</span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </aside>
  );
}
