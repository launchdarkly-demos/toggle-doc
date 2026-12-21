#!/usr/bin/env python3
"""
Creates everything Toggle Doc needs in LaunchDarkly, then writes backend/.env.

  LD_API_TOKEN=api-xxxx python3 scripts/setup_launchdarkly.py

Optional: LD_PROJECT_KEY (default toggle-doc), LD_ENV_KEY (default test),
LD_BASE_URL (default https://app.launchdarkly.com).

Safe to re-run: anything that already exists is left alone (HTTP 409 is reported and skipped).
Standard library only, no pip install needed.
"""
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

TOKEN = os.environ.get("LD_API_TOKEN")
PROJECT = os.environ.get("LD_PROJECT_KEY", "toggle-doc")
ENV = os.environ.get("LD_ENV_KEY", "test")
BASE = os.environ.get("LD_BASE_URL", "https://app.launchdarkly.com").rstrip("/")
ROOT = Path(__file__).resolve().parent.parent

if not TOKEN:
    sys.exit("Set LD_API_TOKEN to a LaunchDarkly API access token with Writer (or Admin) rights.")


def call(method, path, body=None, semantic=False, beta=False, ok_conflict=True):
    headers = {"Authorization": TOKEN, "Content-Type": "application/json"}
    if semantic:
        headers["Content-Type"] = "application/json; domain-model=launchdarkly.semanticpatch"
    if beta:
        headers["LD-API-Version"] = "beta"
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req) as res:
            raw = res.read()
            return res.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode(errors="replace")
        if e.code == 409 and ok_conflict:
            return 409, {}
        return e.code, {"error": raw[:400]}


def report(label, status, payload):
    if status in (200, 201, 204):
        print(f"  ✓ {label}")
    elif status == 409:
        print(f"  · {label} (already exists)")
    else:
        print(f"  ✗ {label}: HTTP {status} {payload.get('error', '')}")


# ---------------------------------------------------------------- project
print(f"Project '{PROJECT}'")
status, _ = call("GET", f"/api/v2/projects/{PROJECT}")
if status == 404:
    status, body = call("POST", "/api/v2/projects", {"key": PROJECT, "name": "Toggle Doc", "tags": ["demo", "healthcare"]})
    report("create project", status, body)
else:
    report("project exists", 409 if status == 200 else status, {})

status, env = call("GET", f"/api/v2/projects/{PROJECT}/environments/{ENV}")
if status != 200:
    sys.exit(f"Could not read environment '{ENV}': HTTP {status} {env}")
sdk_key, client_id = env["apiKey"], env["_id"]

# ---------------------------------------------------------------- metrics
print("Metrics")
METRICS = [
    {"key": "claims-error", "name": "Claims errors", "kind": "custom", "eventKey": "claims-error",
     "isNumeric": False, "successCriteria": "LowerThanBaseline", "randomizationUnits": ["user"],
     "description": "A claim failed to adjudicate. Guarded rollout metric for claims-engine-v2."},
    {"key": "claims-latency", "name": "Claims latency", "kind": "custom", "eventKey": "claims-latency",
     "isNumeric": True, "unit": "ms", "successCriteria": "LowerThanBaseline", "randomizationUnits": ["user"],
     "description": "Adjudication time in milliseconds. Guarded rollout metric for claims-engine-v2."},
    {"key": "appointment-booked", "name": "Appointment booked", "kind": "custom", "eventKey": "appointment-booked",
     "isNumeric": False, "successCriteria": "HigherThanBaseline", "randomizationUnits": ["user"],
     "description": "A member booked a visit. Primary metric for the booking-button-variant experiment."},
    {"key": "booking-viewed", "name": "Booking: viewed", "kind": "custom", "eventKey": "booking-viewed",
     "isNumeric": False, "successCriteria": "HigherThanBaseline", "randomizationUnits": ["user"],
     "description": "Funnel step 1, sent from the browser (React SDK track()) when the booking card is shown."},
    {"key": "booking-started", "name": "Booking: started", "kind": "custom", "eventKey": "booking-started",
     "isNumeric": False, "successCriteria": "HigherThanBaseline", "randomizationUnits": ["user"],
     "description": "Funnel step 2, sent from the browser when a member clicks a booking button."},
]
for m in METRICS:
    status, body = call("POST", f"/api/v2/metrics/{PROJECT}", m)
    report(m["key"], status, body)

# ---------------------------------------------------------------- flags
BOOL = [{"value": True, "name": "On"}, {"value": False, "name": "Off"}]
FLAGS = [
    {"key": "telehealth-video-visits", "name": "Telehealth video visits", "variations": BOOL,
     "description": "Video visits, released state by state as licensing allows.", "tags": ["release"]},
    {"key": "claims-engine-v2", "name": "Claims engine v2", "variations": BOOL,
     "description": "Real-time claims adjudication. Release with a guarded rollout.", "tags": ["release"]},
    {"key": "prior-auth-workflow", "name": "Prior auth 2.0", "variations": BOOL,
     "description": "Electronic prior authorization, piloted clinic by clinic.", "tags": ["release"]},
    {"key": "booking-button-variant", "name": "Booking button variant",
     "variations": [{"value": "classic", "name": "Classic"}, {"value": "one-tap", "name": "One tap"},
                    {"value": "smart-slots", "name": "Smart slots"}],
     "description": "Experiment: which booking flow gets more appointments booked.", "tags": ["experiment"]},
    {"key": "pharmacy-pricing-api", "name": "Pharmacy pricing API", "variations": BOOL,
     "description": "Kill switch for the third-party pharmacy pricing integration.", "tags": ["kill-switch"]},
    {"key": "open-enrollment-banner", "name": "Open enrollment banner",
     "clientSideAvailability": {"usingEnvironmentId": True, "usingMobileKey": False},
     "variations": [
         {"name": "Enrollment open", "value": {
             "enabled": True, "headline": "Open enrollment is open.",
             "body": "Compare 2027 plans and make changes by January 15.",
             "cta": "Compare plans", "endsAt": "2027-01-15T23:59:00-05:00", "color": "#0f766e"}},
         {"name": "Hidden", "value": {"enabled": False}}],
     "description": "Evaluated in the browser. Schedule it on and off with scheduled changes.", "tags": ["client-side"]},
    {"key": "telehealth-platform", "name": "Telehealth platform", "variations": BOOL,
     "description": "Ops switch for the video vendor. Prerequisite of telehealth-video-visits.", "tags": ["kill-switch", "ops"]},
    {"key": "care-cost-estimator", "name": "Care cost estimator", "variations": BOOL,
     "description": "Cost estimates for members, released to a percentage of members.", "tags": ["release"]},
]
print("Flags")
for f in FLAGS:
    body = {"defaults": {"onVariation": 0, "offVariation": len(f["variations"]) - 1 if f["key"] != "booking-button-variant" else 0}, **f}
    status, resp = call("POST", f"/api/v2/flags/{PROJECT}", body)
    report(f["key"], status, resp)


def variation_ids(flag_key):
    status, flag = call("GET", f"/api/v2/flags/{PROJECT}/{flag_key}")
    if status != 200:
        return {}
    return {json.dumps(v["value"], sort_keys=True): v["_id"] for v in flag["variations"]}


def vid(ids, value):
    return ids[json.dumps(value, sort_keys=True)]


def targeting(flag_key, instructions):
    status, body = call("PATCH", f"/api/v2/flags/{PROJECT}/{flag_key}",
                        {"environmentKey": ENV, "instructions": instructions}, semantic=True)
    report(f"{flag_key} targeting in '{ENV}'", status, body)


print(f"Targeting ({ENV})")
ids = variation_ids("telehealth-video-visits")
if ids:
    targeting("telehealth-video-visits", [
        {"kind": "turnFlagOn"},
        {"kind": "addRule", "description": "Licensed states",
         "clauses": [{"contextKind": "user", "attribute": "state", "op": "in", "values": ["NY", "NJ"], "negate": False}],
         "variationId": vid(ids, True)},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, False)},
    ])

ids = variation_ids("prior-auth-workflow")
if ids:
    targeting("prior-auth-workflow", [
        {"kind": "turnFlagOn"},
        {"kind": "addRule", "description": "Pilot clinics",
         "clauses": [{"contextKind": "organization", "attribute": "tier", "op": "in", "values": ["pilot"], "negate": False}],
         "variationId": vid(ids, True)},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, False)},
    ])

ids = variation_ids("claims-engine-v2")
if ids:  # On, serving v1 to everyone: ready for a guarded rollout from the UI.
    targeting("claims-engine-v2", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, False)},
    ])

ids = variation_ids("pharmacy-pricing-api")
if ids:
    targeting("pharmacy-pricing-api", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, True)},
    ])

ids = variation_ids("booking-button-variant")
if ids:  # Serves classic until you start the experiment.
    targeting("booking-button-variant", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, "classic")},
    ])

ids = variation_ids("open-enrollment-banner")
if ids:
    targeting("open-enrollment-banner", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": list(ids.values())[0]},
    ])

# ---------------------------------------------------------------- migration flag
print("Migration flag")
# Migration flags have fixed variations, one per stage; the API creates them from migrationSettings.
status, resp = call("POST", f"/api/v2/flags/{PROJECT}", {
    "key": "claims-store-migration", "name": "Claims store migration", "purpose": "migration",
    "migrationSettings": {"stageCount": 6, "contextKind": "user"}, "tags": ["migration"],
    "description": "Moves claims history from the legacy mainframe to the cloud claims store."})
report("claims-store-migration", status, resp)

ids = variation_ids("claims-store-migration")
if ids:  # Starts at "off": move it through dual write, shadow, live... in the LaunchDarkly UI.
    targeting("claims-store-migration", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(ids, "off")},
    ])

# ---------------------------------------------------------------- segment, prerequisite, rollout
print(f"Segment ({ENV})")
SEGMENT = "licensed-telehealth-states"
status, resp = call("POST", f"/api/v2/segments/{PROJECT}/{ENV}", {
    "key": SEGMENT, "name": "Licensed telehealth states", "tags": ["compliance"],
    "description": "States where our clinicians are licensed for video visits. Reused by every telehealth flag."})
report(SEGMENT, status, resp)
if status in (200, 201):  # only on creation, so a re-run doesn't add the rule twice
    status, resp = call("PATCH", f"/api/v2/segments/{PROJECT}/{ENV}/{SEGMENT}", {"instructions": [
        {"kind": "addRule", "description": "Licensed states",
         "clauses": [{"contextKind": "user", "attribute": "state", "op": "in", "values": ["NY", "NJ"], "negate": False}]},
    ]}, semantic=True)
    report(f"{SEGMENT} rule", status, resp)

print(f"Prerequisite and rollout ({ENV})")
platform_ids = variation_ids("telehealth-platform")
if platform_ids:
    targeting("telehealth-platform", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "variationId": vid(platform_ids, True)},
    ])

ids = variation_ids("telehealth-video-visits")
if ids and platform_ids:
    # Target the segment instead of listing states in the flag, and require the platform to be up.
    instructions = [{"kind": "replaceRules", "rules": [
        {"description": "Licensed states", "variationId": vid(ids, True),
         "clauses": [{"attribute": "segmentMatch", "op": "segmentMatch", "values": [SEGMENT], "negate": False}]}]}]
    status, flag = call("GET", f"/api/v2/flags/{PROJECT}/telehealth-video-visits?env={ENV}")
    prereqs = flag.get("environments", {}).get(ENV, {}).get("prerequisites", []) if status == 200 else []
    if not any(p.get("key") == "telehealth-platform" for p in prereqs):
        instructions.append({"kind": "addPrerequisite", "key": "telehealth-platform",
                             "variationId": vid(platform_ids, True)})
    targeting("telehealth-video-visits", instructions)

ids = variation_ids("care-cost-estimator")
if ids:  # 50/50 by context key: weights are in thousandths of a percent.
    targeting("care-cost-estimator", [
        {"kind": "turnFlagOn"},
        {"kind": "updateFallthroughVariationOrRollout", "rolloutContextKind": "user", "rolloutBucketBy": "key",
         "rolloutWeights": {vid(ids, True): 50000, vid(ids, False): 50000}},
    ])

# ---------------------------------------------------------------- funnel metric group
print("Funnel metric group")
status, me = call("GET", "/api/v2/caller-identity")
group = {"key": "booking-funnel", "name": "Booking funnel", "kind": "funnel", "tags": ["experiment"],
         "description": "Viewed -> started -> booked. Use as the metric of a funnel experiment on booking-button-variant.",
         "metrics": [{"key": "booking-viewed", "nameInGroup": "1. Viewed"},
                     {"key": "booking-started", "nameInGroup": "2. Started"},
                     {"key": "appointment-booked", "nameInGroup": "3. Booked"}]}
if status == 200 and me.get("memberId"):
    group["maintainerId"] = me["memberId"]
status, resp = call("POST", f"/api/v2/projects/{PROJECT}/metric-groups", group, beta=True)
report("booking-funnel", status, resp)

# ---------------------------------------------------------------- AI Config
print("AI Config")
SYSTEM_CONCISE = ("You are the Toggle Doc benefits assistant for members on the {{plan}} plan in {{state}}. "
                  "Answer in one or two sentences. Never give medical advice or ask for health details.")
SYSTEM_DETAILED = ("You are the Toggle Doc benefits assistant for members on the {{plan}} plan in {{state}}. "
                   "Explain coverage clearly: what is covered, what it costs, and any referral or prior "
                   "authorization steps. Never give medical advice or ask for health details.")
status, body = call("POST", f"/api/v2/projects/{PROJECT}/ai-configs",
                    {"key": "benefits-assistant", "name": "Benefits assistant", "mode": "completion",
                     "description": "Member-facing coverage Q&A."}, beta=True)
report("benefits-assistant", status, body)
for var in [
    {"key": "concise", "name": "Concise (Haiku)",
     "model": {"modelName": "claude-haiku-5-5", "parameters": {"max_tokens": 150, "temperature": 0.2}},
     "messages": [{"role": "system", "content": SYSTEM_CONCISE}]},
    {"key": "detailed", "name": "Detailed (Sonnet)",
     "model": {"modelName": "claude-sonnet-5-5", "parameters": {"max_tokens": 600, "temperature": 0.3}},
     "messages": [{"role": "system", "content": SYSTEM_DETAILED}]},
]:
    status, body = call("POST", f"/api/v2/projects/{PROJECT}/ai-configs/benefits-assistant/variations", var, beta=True)
    report(f"benefits-assistant variation '{var['key']}'", status, body)

# ---------------------------------------------------------------- .env
env_file = ROOT / "backend" / ".env"
env_file.write_text(f"LAUNCHDARKLY_SDK_KEY={sdk_key}\nLAUNCHDARKLY_CLIENT_SIDE_ID={client_id}\n")
print(f"\nWrote {env_file.relative_to(ROOT)} (SDK key and client-side ID for '{ENV}').")
print("Next, in the LaunchDarkly UI: set the benefits-assistant AI Config's default targeting to a variation, "
      "then see the README demo script for the guarded rollout, the experiments, the holdout and the migration.")
