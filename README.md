# Toggle Doc: LaunchDarkly × Spring Boot + React

A healthcare demo for LaunchDarkly: one portal for an insurer's **members** and its network's **providers**.
Features are controlled by flags evaluated server-side with the **LaunchDarkly Java Server SDK (7.20.0)**, an
**AI Config** through the **Java AI SDK (0.3.0)**, and one flag in the browser with the **React SDK**. Flag changes
stream to the page in about a second, and an "under the hood" panel shows every evaluation and *why* it got its value.

All patients, claims and clinics are made up. No clinical data is ever put in a LaunchDarkly context.

## What it demonstrates

| Capability | Where in the demo | LaunchDarkly resource |
|---|---|---|
| **Segments** for regulation | Video visits only for members and clinics in licensed states (Maria in NY: on, James in TX: off) | `telehealth-video-visits`: rule `in segment licensed-telehealth-states` (`user.state in [NY, NJ]`) |
| **Prerequisite flags** | Turn the video vendor off and video visits disappear everywhere, without touching the release flag | `telehealth-platform`, a prerequisite of `telehealth-video-visits` |
| **Percentage rollout** | The care cost estimator shows for about half of members, the same half every time | `care-cost-estimator`: 50/50 by `user.key` |
| **Migration flags** | Claims history moves from the legacy mainframe to a cloud store in six stages, with consistency checks | `claims-store-migration` (Java SDK `MigrationBuilder`) |
| **Multi-context** targeting (user + organization) | Prior auth 2.0 for pilot clinics only (Dr. Brooks: on, Dr. Nguyen: off) | `prior-auth-workflow`: rule `organization.tier = pilot` |
| **Server-side enforcement** | "Call the 2.0 API anyway" gets HTTP 403 when the flag is off | Same flag, checked in `ApiController.priorAuth` |
| **Guarded rollout** with auto-rollback | Claims engine v2 is faster until you inject the bug; errors and latency climb and LaunchDarkly rolls back | `claims-engine-v2`, metrics `claims-error`, `claims-latency` |
| **Experimentation** | Three booking flows: classic, one tap, smart slots | `booking-button-variant`, metric `appointment-booked` |
| **Funnel experiment**, browser + server events | Viewed and started are sent with the React SDK's `track()`; booked by the server | Metric group `booking-funnel` |
| **Holdouts** | A slice of members is held out of every experiment, to measure the program's overall lift | Holdout `experiment-holdout` (created in the UI) |
| **Kill switch** | Partner pharmacy pricing off: the partner is never called and members see copay tiers instead | `pharmacy-pricing-api` (in-code fallback is **on**) |
| **AI Configs** | Benefits assistant: model, prompt, `max_tokens` and on/off change at runtime; tokens, duration and success are tracked | `benefits-assistant` (Java AI SDK) |
| **AI Config experiment** | Concise vs Detailed assistant, judged by 👍 / 👎 | Experiment `assistant-answer-quality`, metric `assistant-helpful` |
| **Client-side React SDK** + **scheduled changes** | Open enrollment banner, evaluated in the browser and streamed straight from LaunchDarkly | `open-enrollment-banner` (JSON, client-side available) |
| **Private attributes** | `name` is used for targeting but never stored; the context is shown in the hood panel | `privateAttributes("name")` in `Personas.java` |
| **Real-time streaming** | Change a flag and the page updates without a refresh | `FlagTracker` listener → Server-Sent Events |
| **Evaluation reasons** | RULE_MATCH / FALLTHROUGH / OFF / in experiment, per flag | `boolVariationDetail()` / `stringVariationDetail()` |
| **Observability** (server) | Every request is a trace in LaunchDarkly, with each flag evaluation as a child span; claim errors and latency are recorded | Java observability plugin + Spring Boot tracing |
| **Observability** (browser) + **session replay** | Errors, network timings and replays, masked for PHI, linked to the back-end trace | `@launchdarkly/observability`, `@launchdarkly/session-replay` |
| Graceful degradation | With no SDK key, every flag serves its in-code fallback | Offline mode |

## Layout

```
backend/                       Spring Boot 4.2 on Java 25 (port 8080)
  pom.xml                      LaunchDarkly Java SDK + Java AI SDK
  src/main/java/com/toggledoc/
    LaunchDarklySetup.java     LDClient (with the observability plugin), LDAIClient, OpenTelemetry for Spring tracing
    Personas.java              Builds user and user+organization contexts, private attributes
    FlagService.java           Evaluates server-side flags with reasons
    ClaimsService.java         Claims v1/v2, the injectable bug, claims-error / claims-latency metrics
    ClaimsHistoryService.java  claims-store-migration: legacy vs cloud store reads and writes, consistency check
    AssistantService.java      AI Config evaluation and tracking (the answer text is simulated)
    ApiController.java         REST endpoints, kill switch, server-enforced prior auth
    FlagEventHub.java          Flag changes → Server-Sent Events
    Simulator.java             Background traffic for the guarded rollout and the experiment
frontend/                      React 18 + Vite (port 5173), proxies /api to the back end
  src/App.jsx                  Personas, demo bar, SSE subscription, hood panel
  src/clientFlags.jsx          React SDK provider, observability + session replay plugins, track(), enrollment banner
  src/PatientView.jsx          Member portal
  src/ProviderView.jsx         Provider portal
scripts/setup_launchdarkly.py  Creates the project, flags, segment, prerequisite, rollout, migration flag,
                               metrics, funnel metric group and AI Config
```

## Run it

Requires Java 25, Maven 3.9+, Node 18+ and Python 3 (for the setup script).

1. **Create the LaunchDarkly resources** (once). You need an API access token with Writer rights:

   ```bash
   LD_API_TOKEN=api-xxxx python3 scripts/setup_launchdarkly.py
   ```

   This creates project `toggle-doc`, sets up targeting in the **Test** environment and writes `backend/.env` with
   the SDK key and client-side ID. You can also skip it and copy `backend/.env.example` to `backend/.env` by hand.
   If you set the project up before, run it again: it adds the new flags, segment and funnel, and moves the
   telehealth rule onto the segment. Until then the new flags show `FLAG_NOT_FOUND` and serve their fallbacks.

   For observability and session replay, turn on **Observability** for the project in LaunchDarkly (billing page).
   The back end exports with the SDK key and the browser with the client-side ID; there's nothing else to set.
   Set `LAUNCHDARKLY_OBSERVABILITY=false` to turn the server plugin off.

   Then in LaunchDarkly, open the **benefits-assistant** AI Config and set its default rule to the **Concise
   (Haiku)** variation. Until it's targeted, it serves disabled and the assistant shows as off.

2. **Back end:**

   ```bash
   cd backend
   mvn spring-boot:run
   ```

3. **Front end** (second terminal):

   ```bash
   cd frontend
   npm install
   npm run dev
   ```

4. Open http://localhost:5173.

With no `backend/.env` the app runs **offline**: every flag serves its fallback and the header says so.

## Demo script (about 10 minutes)

1. **Targeting by regulation.** Maria (NY) sees "Video visits available" and a Video visit option on each slot.
   Switch to James (TX): gone. The hood panel shows `RULE_MATCH` for Maria and `FALLTHROUGH` for James.
   Add `TX` to the rule in LaunchDarkly and James's page updates without a refresh.
2. **Clinic-level rollout.** Dr. Brooks (Riverside, pilot) gets Prior auth 2.0 with instant decisions. Dr. Nguyen
   (Lakeside) gets the fax form. Click **Call the 2.0 API anyway**: HTTP 403, because the back end checks the flag too.
3. **Guarded rollout.** Turn on **Simulated traffic** in the demo bar. In LaunchDarkly, start a guarded rollout on
   `claims-engine-v2` serving **On**, watching `claims-error` and `claims-latency`, with automatic rollback on.
   Once v2 traffic shows in the demo bar, turn on **Inject claims v2 bug**: v2's error rate jumps to about 35% and
   LaunchDarkly rolls the release back.
4. **Kill switch.** Turn `pharmacy-pricing-api` off. Prescription prices change to the copay tier fallback right away.
5. **AI Configs.** Ask Maria's assistant "Is an MRI covered?". Change the default rule to **Detailed (Sonnet)**: the
   model pill, prompt and answer length change. Add a rule (for example `plan = gold-ppo` → Detailed), or turn the
   config off and the assistant disappears. The Monitoring tab shows tokens, duration and success counts.
6. **Experiment.** Create an experiment on `booking-button-variant` with `appointment-booked` as the metric and the
   three variations. Leave simulated traffic running: smart slots converts about 44%, one tap 36%, classic 30%.
7. **AI Config experiment.** The experiment `assistant-answer-quality` splits members 50/50 between the Concise (Haiku)
   and Detailed (Sonnet) variations of `benefits-assistant`. The primary metric is `assistant-helpful`, sent when a
   member clicks 👍 on an answer (👍/👎 also feed the AI Config's own feedback monitoring). With simulated traffic,
   Detailed is rated helpful about 72% of the time and Concise about 58%.
8. **Scheduled, client-side flag.** The open enrollment banner comes from the React SDK in the browser. Add a
   scheduled change to turn it off on Jan 16 to show the "set it and walk away" story.
9. **Segments and prerequisites.** The telehealth rule now targets the `licensed-telehealth-states` segment. Add
   `TX` to the segment (not the flag) and James gets video visits. Then turn `telehealth-platform` off, as if the
   video vendor were down: video visits vanish for everyone, and the hood shows `PREREQUISITE_FAILED · telehealth-platform`.
10. **Percentage rollout.** `care-cost-estimator` is at 50%. Switch between Maria, James and Priya: some see
    "Estimate your cost" and some don't, and each one always gets the same answer. Move the slider to 100%.
11. **Migration.** The Claims card shows which store served the page. In LaunchDarkly, move `claims-store-migration`
    through **dual write → shadow → live → ramp down → complete**. In shadow and live both stores are read and
    compared ("✓ stores match"). With simulated traffic on, turn on **Drift cloud claims store**: consistency drops
    and the flag's migration insights show it, along with mainframe vs cloud latency. Claims you submit while the
    stage is **off** only exist in the legacy store, so in shadow they show as a mismatch: that's why you backfill.
12. **Funnel experiment.** Create an experiment on `booking-button-variant` using the `booking-funnel` metric group.
    Simulated traffic fills each step; one tap gets more people to start but loses more of them before booking.
    In the browser, the Network tab shows the `booking-viewed` and `booking-started` events going straight to LaunchDarkly.
13. **Holdout.** In **Experiments → Holdouts**, create `experiment-holdout` (5% of users), then add the booking and
    assistant experiments to it. Held-out members get the control experience, and the hood shows `PREREQUISITE_FAILED` with the
    holdout's key, because LaunchDarkly adds a holdout to an experiment's flag as a prerequisite.
14. **Observability.** Open a trace for `GET /api/state`: each flag evaluation is a child span. Turn on the claims
    bug and open **Errors** to see the adjudication failures with stack traces. Open a **session replay** of your
    own clicks: text is masked (strict privacy) and the replay is tagged with the flags the session evaluated.
15. **Compliance.** Show the audit log for everything changed above, and turn on approvals for the Production environment.

## Notes

- The benefits assistant's **answers are simulated** from the plan data, so no LLM key is needed. Model, provider,
  parameters and the rendered system prompt really do come from the AI Config, and the metrics really are tracked.
  To call a real model, replace `AssistantService.simulate()` with your provider's SDK.
- `scripts/setup_launchdarkly.py` is safe to re-run: anything that already exists is skipped. It hasn't been run against
  a live account yet, so if a step fails it prints the API's error and carries on.
- If your terminal can't find Java, make sure `JAVA_HOME` points to Java 25 (`~/.zprofile` sets this).
