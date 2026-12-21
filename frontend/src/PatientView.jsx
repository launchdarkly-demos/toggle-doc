import { useEffect, useRef, useState } from "react";
import { api } from "./api";
import { useTrack } from "./clientFlags";
import { Assistant, Card, ClaimSubmit } from "./shared";

const money = (n) => `$${n.toLocaleString()}`;

export default function PatientView({ state, refreshKey, reload }) {
  const { persona, flags, data, assistant } = state;
  const plan = data.plan;
  return (
    <>
      <div className="welcome">
        <h1>Hi, {persona.name.split(" ")[0]}</h1>
        <span className="muted">{plan.name} · {persona.state}</span>
      </div>

      <div className="grid2">
        <Card title="Your coverage">
          <div className="meter-label">
            Deductible <strong>{money(plan.deductibleMet)}</strong> of {money(plan.deductible)}
          </div>
          <div className="meter"><div style={{ width: `${Math.min(100, (plan.deductibleMet / plan.deductible) * 100)}%` }} /></div>
          <dl className="facts">
            <div><dt>Out-of-pocket max</dt><dd>{money(plan.outOfPocketMax)}</dd></div>
            <div><dt>Primary care</dt><dd>{money(plan.primaryCopay)} copay</dd></div>
            <div><dt>Specialist</dt><dd>{money(plan.specialistCopay)} copay</dd></div>
            <div><dt>Referrals</dt><dd>{plan.referralsRequired ? "Required" : "Not needed"}</dd></div>
          </dl>
        </Card>
        <Pharmacy persona={persona.id} refreshKey={refreshKey} />
      </div>

      {flags.costEstimator && <CostEstimator plan={plan} />}

      <Booking persona={persona.id} slots={data.slots} variant={flags.bookingVariant} telehealth={flags.telehealth} />

      <Card title="Claims" flag="claims-engine-v2">
        <MigrationInfo history={data.claimsHistory} />
        <table className="table">
          <thead>
            <tr><th>Claim</th><th>Date</th><th>Provider</th><th>Service</th><th>Billed</th><th>You owe</th><th>Status</th></tr>
          </thead>
          <tbody>
            {data.claims.map((c) => (
              <tr key={c.id}>
                <td><code>{c.id}</code></td><td>{c.date}</td><td>{c.provider}</td><td>{c.service}</td>
                <td>{money(c.billed)}</td><td>{money(c.youOwe)}</td>
                <td><span className={`status-pill ${c.status === "Paid" ? "paid" : "pending"}`}>{c.status}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
        <ClaimSubmit persona={persona.id} label="Submit a new claim" onSubmitted={reload} />
      </Card>

      <Assistant persona={persona.id} config={assistant} />
    </>
  );
}

// region booking
/**
 * booking-button-variant is the experiment: three designs of the same booking flow.
 * Its funnel is viewed -> started -> booked. The first two steps are sent from the browser with the
 * React SDK's track(); "appointment-booked" is sent by the server when the booking succeeds.
 */
function Booking({ persona, slots, variant, telehealth }) {
  const [video, setVideo] = useState({});
  const [booked, setBooked] = useState(null);
  const track = useTrack();
  const viewed = useRef(null);

  useEffect(() => setBooked(null), [persona, variant]);

  // One "viewed" per persona and variant, not one per re-render.
  useEffect(() => {
    const key = `${persona}:${variant}`;
    if (viewed.current === key) return;
    viewed.current = key;
    track("booking-viewed");
  }, [persona, variant, track]);

  const book = async (slot) => {
    track("booking-started");
    const r = await api.book(persona, slot.when, telehealth && slot.videoCapable && !!video[slot.id]);
    setBooked({ ...r.data, doctor: slot.doctor });
  };

  const recommended = slots[0];
  return (
    <Card title="Book a visit" flag="booking-button-variant">
      <div className="flagline">
        <span className="pill">Variant: {variant}</span>
        <span className={`pill ${telehealth ? "good" : ""}`}>
          📹 Video visits {telehealth ? "available in your state" : "not yet available in your state"}
        </span>
        <span className="flag-chip java">⚑ telehealth-video-visits</span>
      </div>

      {variant === "smart-slots" && (
        <div className="smart">
          <div>
            <div className="small muted">Recommended for you</div>
            <strong>{recommended.doctor}</strong> · {recommended.when}
            {telehealth && recommended.videoCapable && <span className="pill good">Video available</span>}
          </div>
          <button className="btn big" onClick={() => book(recommended)}>Book this time</button>
        </div>
      )}

      <ul className="slots">
        {slots.map((s) => (
          <li key={s.id}>
            <div>
              <strong>{s.doctor}</strong> <span className="muted">· {s.specialty}</span>
              <div className="small">{s.when}</div>
            </div>
            <div className="slot-actions">
              {telehealth && s.videoCapable && (
                <label className="small video-opt">
                  <input type="checkbox" checked={!!video[s.id]} onChange={(e) => setVideo({ ...video, [s.id]: e.target.checked })} />
                  Video visit
                </label>
              )}
              {variant === "one-tap" ? (
                <button className="btn accent" onClick={() => book(s)}>⚡ Book in one tap</button>
              ) : (
                <button className="btn ghost" onClick={() => book(s)}>{variant === "smart-slots" ? "Choose" : "Book appointment"}</button>
              )}
            </div>
          </li>
        ))}
      </ul>
      {booked && (
        <div className="result ok">
          Booked with {booked.doctor} · {booked.slot} {booked.video && "· 📹 video visit"} · confirmation <code>{booked.confirmation}</code>
        </div>
      )}
    </Card>
  );
}
// endregion

// region migration
const STAGES = ["off", "dualwrite", "shadow", "live", "rampdown", "complete"];

/** Where this page's claims came from: claims-store-migration decides which store(s) are read. */
function MigrationInfo({ history }) {
  if (!history) return null;
  const legacy = (s) => s.startsWith("Legacy");
  return (
    <div className="migration">
      <div className="stages">
        {STAGES.map((s) => (
          <span key={s} className={`stage ${s === history.stage ? "current" : ""}`}>{s}</span>
        ))}
        <span className="flag-chip java">⚑ claims-store-migration</span>
      </div>
      <div className="small">
        Served by <strong>{history.servedBy}</strong>
        {history.storesRead.length > 1 && <> · also read {history.storesRead.find((s) => s !== history.servedBy)}</>}
        {history.consistent === true && <span className="pill good">✓ stores match</span>}
        {history.consistent === false && <span className="pill bad">✗ stores disagree</span>}
        {history.error && <span className="pill bad">Read failed: {history.error}</span>}
        <span className="muted tiny"> {legacy(history.servedBy) ? "· mainframe, ~15 ms" : "· cloud, ~5 ms"}</span>
      </div>
    </div>
  );
}
// endregion

// region cost-estimator
const SERVICES = [
  { name: "MRI, knee", allowed: 1200, kind: "imaging" },
  { name: "Specialist visit", allowed: 0, kind: "specialist" },
  { name: "Physical therapy (6 visits)", allowed: 540, kind: "therapy" },
  { name: "Urgent care visit", allowed: 0, kind: "primary" },
];

/** care-cost-estimator is released to a percentage of members, bucketed by their context key. */
function CostEstimator({ plan }) {
  const [service, setService] = useState(SERVICES[0]);
  const left = Math.max(0, plan.deductible - plan.deductibleMet);
  let cost;
  let how;
  if (service.kind === "specialist") {
    cost = plan.specialistCopay;
    how = "your specialist copay";
  } else if (service.kind === "primary") {
    cost = plan.primaryCopay;
    how = "your primary care copay";
  } else {
    const toDeductible = Math.min(left, service.allowed);
    cost = toDeductible + Math.round((service.allowed - toDeductible) * 0.2);
    how = `${money(toDeductible)} toward your deductible, then 20% coinsurance`;
  }
  return (
    <Card title="Estimate your cost" flag="care-cost-estimator">
      <div className="row">
        <select value={service.name} onChange={(e) => setService(SERVICES.find((s) => s.name === e.target.value))}>
          {SERVICES.map((s) => <option key={s.name}>{s.name}</option>)}
        </select>
        <div className="estimate"><strong>{money(cost)}</strong> <span className="small muted">estimated: {how}</span></div>
      </div>
      <p className="tiny muted">Rolling out to 50% of members. Estimates use in-network rates on {plan.name}.</p>
    </Card>
  );
}
// endregion

function Pharmacy({ persona, refreshKey }) {
  const [rx, setRx] = useState(null);
  useEffect(() => {
    api.pharmacy(persona).then((r) => setRx(r.data));
  }, [persona, refreshKey]);

  return (
    <Card title="Prescription prices" flag="pharmacy-pricing-api">
      {!rx ? (
        <div className="muted">Loading…</div>
      ) : rx.live ? (
        <>
          <div className="small muted">Live prices from {rx.source}</div>
          <table className="table compact">
            <tbody>
              {rx.drugs.map((d) => (
                <tr key={d.name}>
                  <td>{d.name}<div className="tiny muted">{d.tier} · {d.pharmacy}</div></td>
                  <td className="strike">${d.retailPrice}</td>
                  <td><strong>${d.planPrice}</strong></td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      ) : (
        <div className="fallback">
          <div>⚠️ {rx.message}</div>
          <dl className="facts">
            {Object.entries(rx.tiers).map(([tier, cost]) => (
              <div key={tier}><dt>{tier}</dt><dd>{cost}</dd></div>
            ))}
          </dl>
        </div>
      )}
    </Card>
  );
}
