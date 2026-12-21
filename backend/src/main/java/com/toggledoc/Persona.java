package com.toggledoc;

/** A demo user. Everything here is made up: there is no real patient data in this app. */
public record Persona(
    String id,
    String name,
    String role,        // "patient" or "provider"
    String state,       // US state, drives telehealth targeting
    String plan,        // insurance plan key (patients)
    String clinicKey,   // organization context key (providers)
    String clinicName,
    String clinicTier,  // "pilot" or "standard", drives prior-auth targeting
    String blurb) {

  public boolean isProvider() {
    return "provider".equals(role);
  }
}
