package com.toggledoc;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.LDClient;
import com.launchdarkly.sdk.server.MigrationOrigin;
import com.launchdarkly.sdk.server.MigrationStage;
import com.launchdarkly.sdk.server.migrations.Migration;
import com.launchdarkly.sdk.server.migrations.MigrationBuilder;
import com.launchdarkly.sdk.server.migrations.MigrationExecution;
import com.launchdarkly.sdk.server.migrations.MigrationMethodResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Service;

/**
 * Claims history is moving from the legacy mainframe to a cloud store, behind the migration flag
 * claims-store-migration. The Java SDK's migration API reads and writes the right store(s) for the
 * stage the flag serves (off, dual write, shadow, live, ramp down, complete), compares the two reads
 * when both run, and sends latency, error and consistency data to LaunchDarkly.
 *
 * Both stores are in memory. "Drift" (a demo bar toggle) makes the cloud copy disagree with the
 * legacy one, the way a bad backfill would, so the consistency rate drops in LaunchDarkly.
 */
@Service
public class ClaimsHistoryService {
  public static final String LEGACY = "Legacy claims mainframe";
  public static final String CLOUD = "Cloud claims store";

  private final DemoState demo;
  private final Map<String, List<SampleData.Claim>> legacyWrites = new ConcurrentHashMap<>();
  private final Map<String, List<SampleData.Claim>> cloudWrites = new ConcurrentHashMap<>();
  private final Migration<StoreRead, SampleData.Claim, ReadRequest, WriteRequest> migration;

  /** What a reader is asked for. It also collects what happened during the read, for the UI. */
  static final class ReadRequest {
    final String memberKey;
    final Set<String> storesRead = ConcurrentHashMap.newKeySet();
    volatile Boolean consistent; // null when only one store was read

    ReadRequest(String memberKey) {
      this.memberKey = memberKey;
    }
  }

  record StoreRead(ReadRequest request, List<SampleData.Claim> claims) {}

  record WriteRequest(String memberKey, SampleData.Claim claim) {}

  public record History(List<SampleData.Claim> claims, String stage, String servedBy,
                        List<String> storesRead, Boolean consistent, String error) {}

  public ClaimsHistoryService(LDClient ld, DemoState demo) {
    this.demo = demo;
    // region migration
    this.migration = new MigrationBuilder<StoreRead, SampleData.Claim, ReadRequest, WriteRequest>(ld)
        .read(
            req -> read(LEGACY, req),
            req -> read(CLOUD, req),
            // Consistency check: only runs in the stages that read both stores (shadow and live).
            (legacy, cloud) -> {
              boolean same = legacy.claims().equals(cloud.claims());
              legacy.request().consistent = same;
              (same ? demo.migrationConsistent : demo.migrationInconsistent).incrementAndGet();
              return same;
            })
        .write(req -> write(LEGACY, req), req -> write(CLOUD, req))
        .readExecution(MigrationExecution.Parallel()) // in shadow and live, read both stores at once
        .trackLatency(true)
        .trackErrors(true)
        .build()
        .orElseThrow();
    // endregion
  }

  // region read
  /** Reads a member's claims from whichever store(s) the migration stage says. */
  public History history(LDContext ctx, String memberKey, String stage) {
    ReadRequest request = new ReadRequest(memberKey);
    Migration.MigrationResult<StoreRead> result =
        migration.read(Flags.CLAIMS_STORE_MIGRATION, ctx, MigrationStage.OFF, request);
    String servedBy = result.getOrigin() == MigrationOrigin.NEW ? CLOUD : LEGACY;
    (result.getOrigin() == MigrationOrigin.NEW ? demo.migrationCloudReads : demo.migrationLegacyReads).incrementAndGet();
    List<String> stores = request.storesRead.stream().sorted().toList();
    if (!result.isSuccess() || result.getResult().isEmpty()) {
      String error = result.getException().map(Throwable::getMessage).orElse("read failed");
      return new History(List.of(), stage, servedBy, stores, request.consistent, error);
    }
    return new History(result.getResult().get().claims(), stage, servedBy, stores, request.consistent, null);
  }
  // endregion

  /** Records a newly submitted claim in whichever store(s) the stage says. */
  public void record(LDContext ctx, String memberKey, SampleData.Claim claim) {
    migration.write(Flags.CLAIMS_STORE_MIGRATION, ctx, MigrationStage.OFF, new WriteRequest(memberKey, claim));
  }

  private MigrationMethodResult<StoreRead> read(String store, ReadRequest req) {
    request(store);
    req.storesRead.add(store);
    List<SampleData.Claim> claims = new ArrayList<>(SampleData.claims(req.memberKey));
    claims.addAll((store.equals(LEGACY) ? legacyWrites : cloudWrites).getOrDefault(req.memberKey, List.of()));
    if (store.equals(CLOUD) && demo.migrationDrift.get() && !claims.isEmpty()) {
      // The bad backfill: the cloud copy of the first claim lost a $40 adjustment.
      SampleData.Claim c = claims.get(0);
      claims.set(0, new SampleData.Claim(c.id(), c.date(), c.provider(), c.service(), c.billed(), c.youOwe() + 40, c.status()));
    }
    return MigrationMethodResult.Success(new StoreRead(req, List.copyOf(claims)));
  }

  private MigrationMethodResult<SampleData.Claim> write(String store, WriteRequest req) {
    request(store);
    (store.equals(LEGACY) ? legacyWrites : cloudWrites)
        .computeIfAbsent(req.memberKey(), k -> new CopyOnWriteArrayList<>())
        .add(req.claim());
    return MigrationMethodResult.Success(req.claim());
  }

  /** The mainframe is slow, the cloud store is fast: this is what the latency chart in LaunchDarkly shows. */
  private static void request(String store) {
    ThreadLocalRandom rnd = ThreadLocalRandom.current();
    long ms = store.equals(LEGACY) ? 12 + rnd.nextLong(10) : 3 + rnd.nextLong(4);
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
