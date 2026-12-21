package com.toggledoc;

import java.util.List;
import java.util.Map;

/** Fake portal data. None of it is sent to LaunchDarkly. */
public final class SampleData {
  private SampleData() {}

  public record Plan(String key, String name, int deductible, int deductibleMet, int outOfPocketMax,
                     int primaryCopay, int specialistCopay, boolean referralsRequired) {}

  public record Claim(String id, String date, String provider, String service, int billed, int youOwe, String status) {}

  public record Slot(String id, String doctor, String specialty, String when, boolean videoCapable) {}

  public record ScheduledPatient(String time, String patient, String reason, boolean videoCapable) {}

  public record Drug(String name, String tier, int retailPrice, int planPrice, String pharmacy) {}

  public static final Map<String, Plan> PLANS = Map.of(
      "gold-ppo", new Plan("gold-ppo", "Gold PPO", 1000, 820, 4000, 20, 40, false),
      "silver-hmo", new Plan("silver-hmo", "Silver HMO", 2500, 600, 7000, 30, 60, true),
      "bronze-epo", new Plan("bronze-epo", "Bronze EPO", 6000, 150, 9100, 50, 90, false));

  public static List<Claim> claims(Persona p) {
    return claims(p.id());
  }

  /** Seed claims history for a member. Both claims stores start with these. */
  public static List<Claim> claims(String memberKey) {
    return switch (memberKey) {
      case "maria-lopez" -> List.of(
          new Claim("CLM-10482", "Nov 28", "Hudson Imaging", "MRI, left knee", 2400, 180, "Paid"),
          new Claim("CLM-10391", "Nov 02", "Dr. Alan Brooks", "Annual physical", 310, 0, "Paid"),
          new Claim("CLM-10577", "Dec 09", "Bay Physical Therapy", "PT session x3", 540, 120, "Processing"));
      case "james-carter" -> List.of(
          new Claim("CLM-20114", "Dec 01", "Lakeside Medical Group", "Sick visit", 190, 30, "Paid"),
          new Claim("CLM-20190", "Dec 12", "Austin Urgent Care", "X-ray, wrist", 420, 210, "Processing"));
      default -> List.of(
          new Claim("CLM-30022", "Oct 14", "Shore Dermatology", "Specialist visit", 260, 90, "Paid"));
    };
  }

  public static final List<Slot> SLOTS = List.of(
      new Slot("slot-1", "Dr. Alan Brooks", "Family medicine", "Tue, Dec 22 · 9:30 AM", true),
      new Slot("slot-2", "Dr. Rosa Iglesias", "Dermatology", "Tue, Dec 22 · 2:15 PM", false),
      new Slot("slot-3", "Dr. Kim Nguyen", "Internal medicine", "Wed, Dec 23 · 11:00 AM", true),
      new Slot("slot-4", "Dr. Omar Haddad", "Orthopedics", "Mon, Dec 28 · 8:45 AM", false));

  public static List<ScheduledPatient> schedule(Persona p) {
    return List.of(
        new ScheduledPatient("8:30 AM", "J. Alvarez", "Follow-up, blood pressure", true),
        new ScheduledPatient("9:15 AM", "R. Okafor", "New patient intake", false),
        new ScheduledPatient("10:00 AM", "S. Lindqvist", "Medication review", true),
        new ScheduledPatient("11:30 AM", "T. Brennan", "Knee pain, possible MRI", false),
        new ScheduledPatient("1:45 PM", "M. Chowdhury", "Lab results", true));
  }

  public static final List<Drug> DRUGS = List.of(
      new Drug("Atorvastatin 20mg (30 day)", "Tier 1", 38, 5, "CVS · 0.4 mi"),
      new Drug("Metformin ER 500mg (30 day)", "Tier 1", 24, 3, "Walgreens · 0.9 mi"),
      new Drug("Fluticasone inhaler", "Tier 2", 290, 45, "Costco · 2.1 mi"),
      new Drug("Adalimumab (2 pens)", "Specialty", 6900, 250, "Specialty mail order"));

  public static final Map<String, String> COPAY_TIERS = Map.of(
      "Tier 1", "$5 to $10", "Tier 2", "$40 to $60", "Specialty", "20% coinsurance");
}
