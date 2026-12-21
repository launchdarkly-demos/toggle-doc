package com.toggledoc;

import com.launchdarkly.sdk.EvaluationDetail;
import com.launchdarkly.sdk.EvaluationReason;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.LDClient;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class FlagService {
  private final LDClient ld;

  public FlagService(LDClient ld) {
    this.ld = ld;
  }

  public record ServerFlags(
      boolean telehealthPlatform,
      boolean telehealth,
      boolean claimsEngineV2,
      boolean priorAuthV2,
      String bookingVariant,
      boolean pharmacyPricing,
      boolean costEstimator,
      String claimsStoreStage) {}

  // region evaluate
  /** Evaluates every server-side flag for one context and records the reason for each. */
  public ServerFlags evaluate(LDContext ctx, List<Evaluation> log) {
    return new ServerFlags(
        // Ops flag for the video vendor. It is a prerequisite of telehealth-video-visits, so turning it
        // off turns video visits off everywhere (reason PREREQUISITE_FAILED) without touching that flag.
        bool(Flags.TELEHEALTH_PLATFORM, ctx, true, log),
        bool(Flags.TELEHEALTH, ctx, false, log),
        bool(Flags.CLAIMS_ENGINE_V2, ctx, false, log),
        bool(Flags.PRIOR_AUTH_V2, ctx, false, log),
        string(Flags.BOOKING_VARIANT, ctx, "classic", log),
        // A kill switch defaults to ON: if LaunchDarkly is unreachable the integration keeps working.
        bool(Flags.PHARMACY_PRICING, ctx, true, log),
        // Percentage rollout: each member is bucketed by context key, so the same member always gets
        // the same answer while the percentage stays put.
        bool(Flags.COST_ESTIMATOR, ctx, false, log),
        // The migration flag's value is its stage. This read is for display; the migration API
        // evaluates the flag itself when it reads or writes claims.
        string(Flags.CLAIMS_STORE_MIGRATION, ctx, "off", log));
  }

  public boolean bool(String key, LDContext ctx, boolean fallback, List<Evaluation> log) {
    EvaluationDetail<Boolean> d = ld.boolVariationDetail(key, ctx, fallback);
    if (log != null) log.add(new Evaluation(key, d.getValue(), describe(d.getReason()), "java"));
    return d.getValue();
  }

  public String string(String key, LDContext ctx, String fallback, List<Evaluation> log) {
    EvaluationDetail<String> d = ld.stringVariationDetail(key, ctx, fallback);
    if (log != null) log.add(new Evaluation(key, d.getValue(), describe(d.getReason()), "java"));
    return d.getValue();
  }
  // endregion

  public String describe(EvaluationReason r) {
    if (ld.isOffline()) return "FALLBACK · offline";
    return switch (r.getKind()) {
      case RULE_MATCH -> "RULE_MATCH · rule " + (r.getRuleIndex() + 1) + (r.isInExperiment() ? " · in experiment" : "");
      case FALLTHROUGH -> "FALLTHROUGH" + (r.isInExperiment() ? " · in experiment" : "");
      case ERROR -> "ERROR · " + r.getErrorKind();
      // Also what a member held out of experiments sees: a holdout is a prerequisite of the experiment's flag.
      case PREREQUISITE_FAILED -> "PREREQUISITE_FAILED · " + r.getPrerequisiteKey();
      default -> r.getKind().name();
    };
  }

  public boolean isOffline() {
    return ld.isOffline();
  }

  public boolean isConnected() {
    return !ld.isOffline() && ld.isInitialized();
  }
}
