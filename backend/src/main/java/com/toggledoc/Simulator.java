package com.toggledoc;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.LDClient;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Background traffic so guarded rollouts and experiments have data during a live demo.
 * Each tick, synthetic patients submit claims (claims-engine-v2) and see the booking button
 * (booking-button-variant). Conversion rates differ by variant so the experiment has a winner.
 */
@Component
public class Simulator {
  private static final List<String> STATES = List.of("NY", "NJ", "TX", "CA", "FL", "IL");
  private static final List<String> PLANS = List.of("gold-ppo", "silver-hmo", "bronze-epo");
  private static final int PATIENTS_PER_TICK = 25;

  private final LDClient ld;
  private final FlagService flags;
  private final ClaimsService claims;
  private final DemoState demo;
  private final AssistantService assistant;
  private final ClaimsHistoryService history;

  private static final List<String> QUESTIONS = List.of(
      "Is an MRI covered?", "How much of my deductible is left?", "Are video visits covered?",
      "What do prescriptions cost?", "Is physical therapy covered?");
  private static final int ASSISTANT_USERS_PER_TICK = 10;

  private static final int HISTORY_READS_PER_TICK = 10;

  public Simulator(LDClient ld, FlagService flags, ClaimsService claims, DemoState demo, AssistantService assistant,
                   ClaimsHistoryService history) {
    this.ld = ld;
    this.history = history;
    this.flags = flags;
    this.claims = claims;
    this.demo = demo;
    this.assistant = assistant;
  }

  @Scheduled(fixedDelay = 1000)
  public void tick() {
    if (!demo.traffic.get()) return;
    ThreadLocalRandom rnd = ThreadLocalRandom.current();
    for (int i = 0; i < PATIENTS_PER_TICK; i++) {
      String key = "sim-patient-" + rnd.nextInt(1_000_000);
      String state = STATES.get(rnd.nextInt(STATES.size()));
      String plan = PLANS.get(rnd.nextInt(PLANS.size()));
      LDContext ctx = LDContext.builder(key)
          .set("role", "patient")
          .set("state", state)
          .set("plan", plan)
          .set("synthetic", true)
          .build();

      // Benefits assistant experiment: Detailed answers get a thumbs up more often than Concise.
      if (i < ASSISTANT_USERS_PER_TICK) {
        Persona synthetic = new Persona(key, "Simulated patient", "patient", state, plan, null, null, null, "");
        AssistantService.Answer answer = assistant.ask(ctx, synthetic, QUESTIONS.get(rnd.nextInt(QUESTIONS.size())));
        if (answer.enabled()) {
          demo.assistantQuestions.incrementAndGet();
          boolean detailed = answer.config().model() != null && answer.config().model().contains("sonnet");
          boolean helpful = rnd.nextDouble() < (detailed ? 0.72 : 0.58);
          assistant.feedback(ctx, synthetic, helpful);
          if (helpful) demo.assistantHelpful.incrementAndGet();
        }
      }

      boolean v2 = flags.bool(Flags.CLAIMS_ENGINE_V2, ctx, false, null);
      claims.adjudicate(ctx, v2, true);

      // Claims history reads go through the migration, so its latency, error and consistency
      // charts fill in while you move the stage along.
      if (i < HISTORY_READS_PER_TICK) {
        history.history(ctx, key, null);
      }

      // Booking funnel: viewed -> started -> booked. Overall conversion is 30% / 36% / 44%, but the
      // variants lose people at different steps, which is what the funnel experiment shows.
      String variant = flags.string(Flags.BOOKING_VARIANT, ctx, "classic", null);
      double startRate = switch (variant) {
        case "smart-slots" -> 0.66;
        case "one-tap" -> 0.62;
        default -> 0.50;
      };
      double finishRate = switch (variant) {
        case "smart-slots" -> 0.667;
        case "one-tap" -> 0.58;
        default -> 0.60;
      };
      ld.track(Flags.METRIC_BOOKING_VIEWED, ctx);
      demo.bookingViews.incrementAndGet();
      if (rnd.nextDouble() < startRate) {
        ld.track(Flags.METRIC_BOOKING_STARTED, ctx);
        demo.bookingStarts.incrementAndGet();
        if (rnd.nextDouble() < finishRate) {
          ld.track(Flags.METRIC_APPOINTMENT_BOOKED, ctx);
          demo.bookings.incrementAndGet();
        }
      }
    }
  }
}
