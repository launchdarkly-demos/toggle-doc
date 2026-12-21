package com.toggledoc;

import com.launchdarkly.observability.LDObserve;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.LDValue;
import com.launchdarkly.sdk.server.LDClient;
import io.opentelemetry.api.common.Attributes;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

/**
 * Two claims adjudication engines behind claims-engine-v2. v2 is faster, until the presenter
 * turns on the injected bug; then errors and latency climb and a guarded rollout rolls it back.
 */
@Service
public class ClaimsService {
  private final LDClient ld;
  private final DemoState demo;

  public ClaimsService(LDClient ld, DemoState demo) {
    this.ld = ld;
    this.demo = demo;
  }

  public record ClaimResult(String engine, boolean ok, long latencyMs, String decision, String message) {}

  // region claims
  public ClaimResult adjudicate(LDContext ctx, boolean useV2, boolean simulated) {
    ThreadLocalRandom rnd = ThreadLocalRandom.current();
    long latency;
    boolean failed;
    if (useV2) {
      latency = 60 + rnd.nextLong(40);
      failed = rnd.nextDouble() < 0.005;
      if (demo.claimsBug.get()) {           // the "bad deploy"
        latency += 350 + rnd.nextLong(250);
        failed = rnd.nextDouble() < 0.35;
      }
    } else {
      latency = 140 + rnd.nextLong(70);
      failed = rnd.nextDouble() < 0.01;
    }

    if (!simulated) sleep(latency);

    // These two events are the metrics a guarded rollout on claims-engine-v2 watches.
    ld.trackMetric(Flags.METRIC_CLAIMS_LATENCY, ctx, LDValue.ofNull(), latency);
    if (failed) ld.track(Flags.METRIC_CLAIMS_ERROR, ctx);

    (useV2 ? demo.v2Requests : demo.v1Requests).incrementAndGet();
    if (failed) (useV2 ? demo.v2Errors : demo.v1Errors).incrementAndGet();

    String engine = useV2 ? "Claims engine v2 (real-time)" : "Claims engine v1 (batch)";
    // The same numbers go to LaunchDarkly observability: a latency histogram per engine and an error
    // (with stack trace) per failure, alongside the traces the request already produces.
    Attributes attrs = Attributes.builder().put("claims.engine", useV2 ? "v2" : "v1").put("synthetic", simulated).build();
    LDObserve.recordHistogram("claims.adjudication.latency_ms", latency, attrs);
    if (failed) {
      LDObserve.recordError(new IllegalStateException("Claims " + (useV2 ? "v2" : "v1")
          + " adjudication failed: upstream eligibility timeout"), attrs);
      return new ClaimResult(engine, false, latency, "ERROR", "Adjudication failed: upstream eligibility timeout.");
    }
    String decision = rnd.nextDouble() < 0.85 ? "APPROVED" : "PENDING REVIEW";
    String message = useV2
        ? "Decision returned in real time. Estimated member cost shown immediately."
        : "Claim queued for the nightly batch. Expect a decision in 3 to 5 business days.";
    return new ClaimResult(engine, true, latency, decision, message);
  }
  // endregion

  private static void sleep(long ms) {
    try {
      Thread.sleep(Math.min(ms, 1500));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
