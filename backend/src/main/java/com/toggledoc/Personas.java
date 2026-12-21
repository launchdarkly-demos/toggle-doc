package com.toggledoc;

import com.launchdarkly.sdk.ContextBuilder;
import com.launchdarkly.sdk.ContextKind;
import com.launchdarkly.sdk.LDContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class Personas {
  private Personas() {}

  public static final List<Persona> ALL = List.of(
      new Persona("maria-lopez", "Maria Lopez", "patient", "NY", "gold-ppo", null, null, null,
          "Patient · New York · Gold PPO"),
      new Persona("james-carter", "James Carter", "patient", "TX", "silver-hmo", null, null, null,
          "Patient · Texas · Silver HMO"),
      new Persona("priya-shah", "Priya Shah", "patient", "NJ", "bronze-epo", null, null, null,
          "Patient · New Jersey · Bronze EPO"),
      new Persona("dr-alan-brooks", "Dr. Alan Brooks", "provider", "NY", null,
          "riverside-family-clinic", "Riverside Family Clinic", "pilot",
          "Provider · Riverside Family Clinic (pilot clinic)"),
      new Persona("dr-kim-nguyen", "Dr. Kim Nguyen", "provider", "TX", null,
          "lakeside-medical-group", "Lakeside Medical Group", "standard",
          "Provider · Lakeside Medical Group"));

  public static Optional<Persona> find(String id) {
    return ALL.stream().filter(p -> p.id().equals(id)).findFirst();
  }

  // region contexts
  /**
   * Patients evaluate as a single "user" context. Providers evaluate as a multi-context
   * (user + organization), so a rule can target a whole clinic.
   * The name is a private attribute: LaunchDarkly uses it for targeting in the SDK but never
   * stores it. Nothing clinical (diagnoses, claims, member IDs) is ever put in a context.
   */
  public static LDContext context(Persona p) {
    ContextBuilder user = LDContext.builder(p.id())
        .name(p.name())
        .set("role", p.role())
        .set("state", p.state())
        .privateAttributes("name");
    if (p.plan() != null) {
      user.set("plan", p.plan());
    }
    if (!p.isProvider()) {
      return user.build();
    }
    LDContext clinic = LDContext.builder(ContextKind.of("organization"), p.clinicKey())
        .name(p.clinicName())
        .set("tier", p.clinicTier())
        .set("state", p.state())
        .build();
    return LDContext.createMulti(user.build(), clinic);
  }
  // endregion

  /** The same context as JSON, for the browser SDK, so both SDKs see the same targeting. */
  public static Map<String, Object> browserContext(Persona p) {
    Map<String, Object> user = new LinkedHashMap<>();
    user.put("key", p.id());
    user.put("name", p.name());
    user.put("role", p.role());
    user.put("state", p.state());
    if (p.plan() != null) user.put("plan", p.plan());
    user.put("_meta", Map.of("privateAttributes", List.of("name")));
    if (!p.isProvider()) {
      Map<String, Object> single = new LinkedHashMap<>();
      single.put("kind", "user");
      single.putAll(user);
      return single;
    }
    Map<String, Object> org = new LinkedHashMap<>();
    org.put("key", p.clinicKey());
    org.put("name", p.clinicName());
    org.put("tier", p.clinicTier());
    org.put("state", p.state());
    Map<String, Object> multi = new LinkedHashMap<>();
    multi.put("kind", "multi");
    multi.put("user", user);
    multi.put("organization", org);
    return multi;
  }
}
