package com.toggledoc;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

/** Presenter controls: the injectable claims bug and the background traffic generator. */
@Component
public class DemoState {
  public final AtomicBoolean claimsBug = new AtomicBoolean(false);
  public final AtomicBoolean traffic = new AtomicBoolean(false);
  public final AtomicBoolean migrationDrift = new AtomicBoolean(false);

  public final AtomicLong v1Requests = new AtomicLong();
  public final AtomicLong v1Errors = new AtomicLong();
  public final AtomicLong v2Requests = new AtomicLong();
  public final AtomicLong v2Errors = new AtomicLong();
  public final AtomicLong bookings = new AtomicLong();
  public final AtomicLong assistantQuestions = new AtomicLong();
  public final AtomicLong assistantHelpful = new AtomicLong();
  public final AtomicLong bookingViews = new AtomicLong();
  public final AtomicLong bookingStarts = new AtomicLong();
  public final AtomicLong migrationLegacyReads = new AtomicLong();
  public final AtomicLong migrationCloudReads = new AtomicLong();
  public final AtomicLong migrationConsistent = new AtomicLong();
  public final AtomicLong migrationInconsistent = new AtomicLong();

  public record Stats(boolean claimsBug, boolean traffic, boolean migrationDrift,
                      long v1Requests, long v1Errors, long v2Requests, long v2Errors,
                      long bookingViews, long bookingStarts, long bookings,
                      long assistantQuestions, long assistantHelpful,
                      long migrationLegacyReads, long migrationCloudReads,
                      long migrationConsistent, long migrationInconsistent) {}

  public Stats stats() {
    return new Stats(claimsBug.get(), traffic.get(), migrationDrift.get(),
        v1Requests.get(), v1Errors.get(), v2Requests.get(), v2Errors.get(),
        bookingViews.get(), bookingStarts.get(), bookings.get(),
        assistantQuestions.get(), assistantHelpful.get(),
        migrationLegacyReads.get(), migrationCloudReads.get(),
        migrationConsistent.get(), migrationInconsistent.get());
  }
}
