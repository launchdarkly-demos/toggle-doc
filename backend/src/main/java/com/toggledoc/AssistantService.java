package com.toggledoc;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.LDClient;
import com.launchdarkly.sdk.server.ai.AICompletionConfig;
import com.launchdarkly.sdk.server.ai.AICompletionConfigDefault;
import com.launchdarkly.sdk.server.ai.LDAIClient;
import com.launchdarkly.sdk.server.ai.LDAIConfigTracker;
import com.launchdarkly.sdk.server.ai.datamodel.LDAIConfigTypes.Message;
import com.launchdarkly.sdk.server.ai.datamodel.LDAITrackingTypes.FeedbackKind;
import com.launchdarkly.sdk.server.ai.datamodel.LDAITrackingTypes.TokenUsage;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

/**
 * The benefits assistant. Model, provider, prompt and parameters come from the AI Config
 * "benefits-assistant", so they can change (or the assistant can be switched off) at runtime.
 *
 * The answer itself is SIMULATED from the plan data below, so the demo needs no LLM API key.
 * Swap simulate() for a real provider call; the AI Config already hands you the model name,
 * parameters and the rendered system prompt.
 */
@Service
public class AssistantService {
  private final LDAIClient ai;
  private final LDClient ld;

  public AssistantService(LDAIClient ai, LDClient ld) {
    this.ai = ai;
    this.ld = ld;
  }

  public record AssistantConfig(boolean enabled, String model, String provider, Object maxTokens, String systemPrompt) {}

  public record Answer(boolean enabled, String text, AssistantConfig config, long latencyMs, long tokens) {}

  // region ai-config
  public AssistantConfig config(LDContext ctx, Persona p) {
    AICompletionConfig cfg = ai.completionConfig(
        Flags.BENEFITS_ASSISTANT, ctx, AICompletionConfigDefault.disabled(), variables(p));
    return describe(cfg);
  }

  public Answer ask(LDContext ctx, Persona p, String question) {
    AICompletionConfig cfg = ai.completionConfig(
        Flags.BENEFITS_ASSISTANT, ctx, AICompletionConfigDefault.disabled(), variables(p));
    AssistantConfig info = describe(cfg);
    if (!cfg.isEnabled()) {
      return new Answer(false, null, info, 0, 0);
    }
    LDAIConfigTracker tracker = cfg.createTracker();
    long start = System.nanoTime();
    String text = simulate(question, p, maxTokens(info));
    long latency = 250 + ThreadLocalRandom.current().nextLong(500) + (System.nanoTime() - start) / 1_000_000;

    long input = (info.systemPrompt() == null ? 0 : info.systemPrompt().length() / 4) + question.length() / 4;
    long output = text.length() / 4;
    tracker.trackDuration(Duration.ofMillis(latency));
    tracker.trackTokens(new TokenUsage(input + output, input, output));
    tracker.trackSuccess();
    return new Answer(true, text, info, latency, input + output);
  }

  /**
   * Thumbs up or down on an answer. Feedback goes to the AI Config's own monitoring, and a
   * thumbs up also sends "assistant-helpful", the primary metric of the assistant experiment.
   */
  public boolean feedback(LDContext ctx, Persona p, boolean helpful) {
    AICompletionConfig cfg = ai.completionConfig(
        Flags.BENEFITS_ASSISTANT, ctx, AICompletionConfigDefault.disabled(), variables(p));
    if (!cfg.isEnabled()) return false;
    cfg.createTracker().trackFeedback(helpful ? FeedbackKind.POSITIVE : FeedbackKind.NEGATIVE);
    if (helpful) ld.track(Flags.METRIC_ASSISTANT_HELPFUL, ctx);
    return true;
  }
  // endregion

  private static Map<String, Object> variables(Persona p) {
    SampleData.Plan plan = p.plan() == null ? null : SampleData.PLANS.get(p.plan());
    return Map.of(
        "plan", plan == null ? "your clinic's contracted plans" : plan.name(),
        "state", p.state(),
        "role", p.role());
  }

  private static AssistantConfig describe(AICompletionConfig cfg) {
    String model = cfg.getModel() == null ? null : cfg.getModel().getName();
    Object maxTokens = cfg.getModel() == null ? null : cfg.getModel().getParameter("max_tokens");
    String provider = cfg.getProvider() == null ? null : cfg.getProvider().getName();
    String system = null;
    List<Message> messages = cfg.getMessages();
    if (messages != null) {
      system = messages.stream()
          .filter(m -> m.getRole() == Message.Role.SYSTEM)
          .map(Message::getContent)
          .findFirst().orElse(null);
    }
    return new AssistantConfig(cfg.isEnabled(), model, provider, maxTokens, system);
  }

  private static int maxTokens(AssistantConfig info) {
    if (info.maxTokens() instanceof Number n) return n.intValue();
    return 300;
  }

  /** Canned, plan-aware answers. Short variations (max_tokens < 200) get one sentence. */
  private static String simulate(String question, Persona p, int maxTokens) {
    SampleData.Plan plan = p.plan() == null ? SampleData.PLANS.get("gold-ppo") : SampleData.PLANS.get(p.plan());
    String q = question.toLowerCase(Locale.ROOT);
    String headline;
    String detail;
    if (q.contains("mri") || q.contains("imaging") || q.contains("x-ray")) {
      headline = "Yes, an MRI is covered on " + plan.name() + " after your deductible, when it's medically necessary.";
      detail = "You've met $" + plan.deductibleMet() + " of your $" + plan.deductible() + " deductible. "
          + "MRIs need prior authorization, which your doctor's office submits. "
          + (plan.referralsRequired() ? "Your HMO also needs a referral from your primary care doctor. " : "")
          + "Choosing an in-network imaging center usually costs far less than a hospital.";
    } else if (q.contains("telehealth") || q.contains("video") || q.contains("virtual")) {
      headline = "Video visits are covered at your primary care copay of $" + plan.primaryCopay() + ".";
      detail = "Whether you can book one depends on where you are: video visits are rolling out state by state, "
          + "and the portal shows the option when it's available in " + p.state() + ".";
    } else if (q.contains("deductible") || q.contains("out of pocket") || q.contains("oop")) {
      headline = "You've met $" + plan.deductibleMet() + " of your $" + plan.deductible() + " deductible this year.";
      detail = "Your out-of-pocket maximum is $" + plan.outOfPocketMax()
          + ". After you reach it, covered in-network care costs you nothing for the rest of the plan year.";
    } else if (q.contains("prescription") || q.contains("drug") || q.contains("pharmacy") || q.contains("rx")) {
      headline = "Tier 1 generics cost $5 to $10 on your plan; specialty drugs are 20% coinsurance.";
      detail = "Use the pharmacy price check in the portal to compare nearby pharmacies and mail order.";
    } else if (q.contains("physical therapy") || q.contains("pt ")) {
      headline = "Physical therapy is covered up to 30 visits a year at your specialist copay of $" + plan.specialistCopay() + ".";
      detail = plan.referralsRequired() ? "Your HMO needs a referral first." : "No referral is needed on your plan.";
    } else {
      headline = "I can help with coverage, costs, prescriptions and finding care on " + plan.name() + ".";
      detail = "Try asking whether a service is covered, how much of your deductible is left, or what a prescription costs.";
    }
    String text = maxTokens < 200 ? headline : headline + " " + detail;
    return text + "\n\nThis is general plan information, not medical advice.";
  }
}
