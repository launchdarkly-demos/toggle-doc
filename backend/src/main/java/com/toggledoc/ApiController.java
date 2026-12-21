package com.toggledoc;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.LDClient;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class ApiController {
  private final LDClient ld;
  private final FlagService flags;
  private final ClaimsService claims;
  private final ClaimsHistoryService history;
  private final AssistantService assistant;
  private final DemoState demo;
  private final FlagEventHub hub;
  private final String clientSideId;

  public ApiController(LDClient ld, FlagService flags, ClaimsService claims, ClaimsHistoryService history,
                       AssistantService assistant, DemoState demo, FlagEventHub hub,
                       @Value("${launchdarkly.client-side-id:}") String clientSideId) {
    this.ld = ld;
    this.flags = flags;
    this.claims = claims;
    this.history = history;
    this.assistant = assistant;
    this.demo = demo;
    this.hub = hub;
    this.clientSideId = clientSideId;
  }

  private static Persona persona(String id) {
    return Personas.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown persona " + id));
  }

  @GetMapping("/config")
  public Map<String, Object> config() {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("offline", flags.isOffline());
    out.put("connected", flags.isConnected());
    out.put("clientSideId", clientSideId == null || clientSideId.isBlank() ? null : clientSideId);
    out.put("personas", Personas.ALL);
    return out;
  }

  /** Everything the portal needs for one persona, plus the evaluation log for the hood panel. */
  @GetMapping("/state")
  public Map<String, Object> state(@RequestParam String persona) {
    Persona p = persona(persona);
    LDContext ctx = Personas.context(p);
    List<Evaluation> log = new ArrayList<>();
    FlagService.ServerFlags f = flags.evaluate(ctx, log);
    AssistantService.AssistantConfig ai = assistant.config(ctx, p);
    log.add(new Evaluation(Flags.BENEFITS_ASSISTANT,
        ai.enabled() ? "enabled · " + ai.model() : "disabled", "AI Config", "java-ai"));

    Map<String, Object> data = new LinkedHashMap<>();
    if (p.isProvider()) {
      data.put("schedule", SampleData.schedule(p));
    } else {
      data.put("plan", SampleData.PLANS.get(p.plan()));
      // Read through the claims-store-migration flag: legacy store, cloud store, or both.
      ClaimsHistoryService.History h = history.history(ctx, p.id(), f.claimsStoreStage());
      data.put("claims", h.claims());
      data.put("claimsHistory", h);
      data.put("slots", SampleData.SLOTS);
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("persona", p);
    out.put("context", Personas.browserContext(p));
    out.put("flags", f);
    out.put("assistant", ai);
    out.put("evaluations", log);
    out.put("data", data);
    return out;
  }

  private static final DateTimeFormatter CLAIM_DATE = DateTimeFormatter.ofPattern("MMM dd", Locale.US);

  @PostMapping("/claims")
  public ClaimsService.ClaimResult submitClaim(@RequestParam String persona) {
    Persona p = persona(persona);
    LDContext ctx = Personas.context(p);
    ClaimsService.ClaimResult result = claims.adjudicate(ctx, flags.bool(Flags.CLAIMS_ENGINE_V2, ctx, false, null), false);
    if (result.ok() && !p.isProvider()) {
      // Written through the migration flag too: legacy only when it's off, both stores in dual write
      // and later, cloud only once it's complete.
      history.record(ctx, p.id(), new SampleData.Claim(
          "CLM-" + (50000 + (int) (Math.random() * 9999)), LocalDate.now().format(CLAIM_DATE),
          "Toggle Doc portal", "Submitted claim", 250, "APPROVED".equals(result.decision()) ? 40 : 0,
          "APPROVED".equals(result.decision()) ? "Paid" : "Processing"));
    }
    return result;
  }

  // region kill-switch
  @GetMapping("/pharmacy")
  public Map<String, Object> pharmacy(@RequestParam String persona) {
    LDContext ctx = Personas.context(persona(persona));
    Map<String, Object> out = new LinkedHashMap<>();
    if (flags.bool(Flags.PHARMACY_PRICING, ctx, true, null)) {
      out.put("live", true);
      out.put("source", "RxCompare partner API");
      out.put("drugs", SampleData.DRUGS);
    } else {
      // Switched off: the partner is never called, and members see a graceful fallback.
      out.put("live", false);
      out.put("message", "Live pharmacy pricing is temporarily unavailable. Your plan's standard copay tiers apply.");
      out.put("tiers", SampleData.COPAY_TIERS);
    }
    return out;
  }
  // endregion

  @PostMapping("/assistant")
  public AssistantService.Answer ask(@RequestParam String persona, @RequestBody Map<String, String> body) {
    Persona p = persona(persona);
    String question = body.getOrDefault("question", "").trim();
    if (question.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "question is required");
    return assistant.ask(Personas.context(p), p, question);
  }

  @PostMapping("/assistant/feedback")
  public Map<String, Object> assistantFeedback(@RequestParam String persona, @RequestBody Map<String, Boolean> body) {
    Persona p = persona(persona);
    boolean helpful = Boolean.TRUE.equals(body.get("helpful"));
    return Map.of("recorded", assistant.feedback(Personas.context(p), p, helpful), "helpful", helpful);
  }

  @PostMapping("/appointments")
  public Map<String, Object> book(@RequestParam String persona, @RequestBody Map<String, String> body) {
    Persona p = persona(persona);
    LDContext ctx = Personas.context(p);
    // Conversion metric for the booking-button-variant experiment.
    ld.track(Flags.METRIC_APPOINTMENT_BOOKED, ctx);
    demo.bookings.incrementAndGet();
    boolean video = Boolean.parseBoolean(body.getOrDefault("video", "false"))
        && flags.bool(Flags.TELEHEALTH, ctx, false, null);
    return Map.of("booked", true, "slot", body.getOrDefault("slot", ""), "video", video,
        "confirmation", "APT-" + (100000 + (int) (Math.random() * 900000)));
  }

  // region server-enforced
  /** The UI hides prior auth 2.0 when the flag is off, and the API enforces it as well. */
  @PostMapping("/prior-auth")
  public ResponseEntity<Map<String, Object>> priorAuth(@RequestParam String persona, @RequestBody Map<String, String> body) {
    Persona p = persona(persona);
    if (!p.isProvider()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Providers only");
    LDContext ctx = Personas.context(p);
    if (!flags.bool(Flags.PRIOR_AUTH_V2, ctx, false, null)) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
          "error", "Prior auth 2.0 is not enabled for " + p.clinicName() + "."));
    }
    String service = body.getOrDefault("service", "MRI, knee");
    boolean auto = !service.toLowerCase().contains("surgery");
    return ResponseEntity.ok(Map.of(
        "id", "PA-" + (40000 + (int) (Math.random() * 9999)),
        "service", service,
        "status", auto ? "AUTO-APPROVED" : "SENT FOR CLINICAL REVIEW",
        "turnaround", auto ? "Instant: meets coverage criteria" : "Typical decision in 24 hours"));
  }
  // endregion

  @GetMapping("/demo")
  public DemoState.Stats demoStats() {
    return demo.stats();
  }

  @PostMapping("/demo")
  public DemoState.Stats updateDemo(@RequestBody Map<String, Boolean> body) {
    if (body.containsKey("claimsBug")) demo.claimsBug.set(body.get("claimsBug"));
    if (body.containsKey("traffic")) demo.traffic.set(body.get("traffic"));
    if (body.containsKey("migrationDrift")) demo.migrationDrift.set(body.get("migrationDrift"));
    return demo.stats();
  }

  @GetMapping(path = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  public SseEmitter events() {
    return hub.subscribe();
  }
}
