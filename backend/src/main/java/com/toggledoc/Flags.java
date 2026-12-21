package com.toggledoc;

/** Every LaunchDarkly key the app uses, in one place. */
public final class Flags {
  private Flags() {}

  // Feature flags evaluated on the server (Java SDK)
  public static final String TELEHEALTH = "telehealth-video-visits";   // boolean, targeted by user.state
  public static final String CLAIMS_ENGINE_V2 = "claims-engine-v2";    // boolean, guarded rollout
  public static final String PRIOR_AUTH_V2 = "prior-auth-workflow";    // boolean, targeted by organization.tier
  public static final String BOOKING_VARIANT = "booking-button-variant"; // string, experiment
  public static final String PHARMACY_PRICING = "pharmacy-pricing-api"; // boolean kill switch
  public static final String TELEHEALTH_PLATFORM = "telehealth-platform"; // boolean, prerequisite of TELEHEALTH
  public static final String COST_ESTIMATOR = "care-cost-estimator";   // boolean, 50% percentage rollout
  public static final String CLAIMS_STORE_MIGRATION = "claims-store-migration"; // migration flag, 6 stages

  // Flag evaluated in the browser (React SDK); must be "available to client-side SDKs"
  public static final String ENROLLMENT_BANNER = "open-enrollment-banner"; // JSON, scheduled

  // AI Config (Java AI SDK)
  public static final String BENEFITS_ASSISTANT = "benefits-assistant";

  // Metric event keys
  public static final String METRIC_CLAIMS_ERROR = "claims-error";
  public static final String METRIC_CLAIMS_LATENCY = "claims-latency";
  public static final String METRIC_APPOINTMENT_BOOKED = "appointment-booked";
  public static final String METRIC_ASSISTANT_HELPFUL = "assistant-helpful";
  // Booking funnel: viewed and started are sent from the browser (React SDK track()), booked from the server.
  public static final String METRIC_BOOKING_VIEWED = "booking-viewed";
  public static final String METRIC_BOOKING_STARTED = "booking-started";
}
