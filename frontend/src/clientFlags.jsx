import { useCallback, useEffect, useRef } from "react";
import { LDProvider, useFlags, useLDClient } from "launchdarkly-react-client-sdk";
import Observability from "@launchdarkly/observability";
import SessionReplay from "@launchdarkly/session-replay";

export const ENROLLMENT_FLAG = "open-enrollment-banner";

// region observability
// Observability and session replay are plugins to the browser SDK: they start with it and send
// errors, logs, traces and replays to LaunchDarkly, tagged with the flags each session evaluated.
// Created once, and only when there is a client-side ID: the SDK registers its plugins when it initializes.
let plugins;
const getPlugins = () => (plugins ??= [
  new Observability({
    serviceName: "toggle-doc-web",
    // Adds a W3C traceparent to /api calls, so each browser request links to its Spring Boot trace.
    tracingOrigins: true,
    // Request timings only: headers and bodies can hold member data, so they are never recorded.
    networkRecording: { enabled: true, recordHeadersAndBody: false },
  }),
  new SessionReplay({
    serviceName: "toggle-doc-web",
    // A health portal shows member data on screen, so replays mask all text and inputs.
    // ("default" masks inputs and likely PII only; "none" masks nothing.)
    privacySetting: "strict",
  }),
]);
// endregion

// The client-side ID is public (it ships to every browser), unlike the server-side SDK key.
// The browser SDK evaluates the same context the Java back end built, so targeting matches on
// both sides. Only flags marked "available to client-side SDKs" reach the browser.
export function ClientFlagsProvider({ clientSideID, context, onFlagChange, children }) {
  if (!clientSideID || !context) return children;
  return (
    <LDProvider
      clientSideID={clientSideID}
      context={context}
      deferInitialization // wait for the server's context instead of starting anonymous
      timeout={5}
      options={{ plugins: getPlugins() }}
      reactOptions={{ useCamelCaseFlagKeys: false }}
    >
      <ContextSync context={context} onFlagChange={onFlagChange} />
      {children}
    </LDProvider>
  );
}

// Switching personas re-identifies the browser SDK; changes stream straight from LaunchDarkly.
function ContextSync({ context, onFlagChange }) {
  const client = useLDClient();
  const current = useRef(JSON.stringify(context));

  useEffect(() => {
    const json = JSON.stringify(context);
    if (!client || json === current.current) return;
    current.current = json;
    client.identify(context);
  }, [client, context]);

  useEffect(() => {
    if (!client || !onFlagChange) return;
    const handler = (changes) => onFlagChange(Object.keys(changes));
    client.on("change", handler);
    return () => client.off("change", handler);
  }, [client, onFlagChange]);

  return null;
}

// region track
/**
 * Sends a custom event from the browser SDK, for the same context the server evaluates, so it counts
 * toward experiments on server-side flags too. Without a client-side ID it does nothing.
 */
export function useTrack() {
  const client = useLDClient();
  return useCallback((key, data, value) => client?.track(key, data, value), [client]);
}
// endregion

export function useEnrollmentBanner() {
  return useFlags()[ENROLLMENT_FLAG];
}

/** Open enrollment banner: a JSON flag evaluated in the browser, scheduled on and off in LaunchDarkly. */
export function EnrollmentBanner() {
  const banner = useEnrollmentBanner();
  if (!banner?.enabled) return null;
  return (
    <div className="enrollment" style={{ "--accent": banner.color || "#0f766e" }}>
      <div>
        <strong>{banner.headline || "Open enrollment is here"}</strong>
        {banner.body && <span> {banner.body}</span>}
      </div>
      <div className="enrollment-right">
        {banner.endsAt && <span className="muted">Ends {new Date(banner.endsAt).toLocaleDateString()}</span>}
        <button className="btn small light">{banner.cta || "Review plans"}</button>
        <FlagChip flag={ENROLLMENT_FLAG} sdk="react" />
      </div>
    </div>
  );
}

export function FlagChip({ flag, sdk = "java" }) {
  return <span className={`flag-chip ${sdk}`} title={`Controlled by ${flag}`}>⚑ {flag}</span>;
}
