package de.immomaster.admin.internal.parameter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.DeletionTestData;
import de.immomaster.common.error.BusinessException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec 2.3.3: a settlement parameter can't slip in while a calculation runs. Commits for real,
 * because the lock and the check work across transactions; the data is removed afterwards. The
 * other order (the change first, a new run waits and reads the new value) is the lock's own
 * behaviour, tested in {@code SettlementHoldCalculationsTests}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SystemParameterCalculationTests {

  private static final String KEY = "costs.co2-tiers";

  @Autowired SystemParameterService service;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;

  private final ExecutorService executor = Executors.newFixedThreadPool(2);
  private long propertyId;
  private String originalValue;
  private long originalVersion;
  private long auditBefore;

  @BeforeEach
  void setUp() {
    originalValue =
        jdbc.queryForObject(
            "SELECT param_value FROM system_parameter WHERE param_key = ?", String.class, KEY);
    originalVersion =
        jdbc.queryForObject(
            "SELECT version FROM system_parameter WHERE param_key = ?", Long.class, KEY);
    auditBefore = jdbc.queryForObject("SELECT coalesce(max(id), 0) FROM audit_log", Long.class);
    DeletionTestData data = new DeletionTestData(jdbc);
    propertyId = data.property("Haus Parallel");
    data.period(propertyId, 2025, "OPEN", null);
  }

  @AfterEach
  void cleanUp() {
    executor.shutdownNow();
    jdbc.update("DELETE FROM settlement_period WHERE property_id = ?", propertyId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    // only needed if a change got through (the test failed): undo it and its audit entry
    jdbc.update(
        "UPDATE system_parameter SET param_value = ?, version = ? WHERE param_key = ?",
        originalValue,
        originalVersion,
        KEY);
    jdbc.update(
        "DELETE FROM audit_log WHERE id > ? AND action = ?",
        auditBefore,
        SystemParameterService.AUDIT_ACTION);
  }

  @Test
  @DisplayName("2.3.3: changing the CO2 tiers waits for a running calculation and is then refused")
  void changeWaitsForRunningCalculation() throws Exception {
    long version = originalVersion;
    CountDownLatch running = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // stands for a calculation run: settlement's lock held shared, CALCULATED at its commit
    CompletableFuture<Void> run =
        CompletableFuture.runAsync(
            () ->
                tx.executeWithoutResult(s -> {
                  jdbc.queryForList("SELECT pg_advisory_xact_lock_shared(42001, 0)");
                  running.countDown();
                  waitFor(finish);
                  jdbc.update(
                      "UPDATE settlement_period SET status = 'CALCULATED' WHERE property_id = ?",
                      propertyId);
                }),
            executor);
    CompletableFuture<Void> change = null;
    try {
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      change = CompletableFuture.runAsync(() -> updateAsAdmin(version), executor);
      await()
          .atMost(Duration.ofSeconds(10))
          .until(() ->
              jdbc.queryForObject(
                      "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                          + " AND wait_event = 'advisory' AND datname = current_database()"
                          + " AND pid <> pg_backend_pid()"
                          + " AND query ILIKE '%pg_advisory_xact_lock(%'",
                      Integer.class)
                  > 0);
      assertThat(change.isDone()).as("the change waits for the run").isFalse();
    } finally {
      finish.countDown();
      // both must be done before the clean-up removes their data
      CompletableFuture.allOf(run, change == null ? run : change)
          .handle((r, e) -> null)
          .get(10, TimeUnit.SECONDS);
    }
    run.get(10, TimeUnit.SECONDS);

    CompletableFuture<Void> refused = change;
    assertThatThrownBy(() -> refused.get(10, TimeUnit.SECONDS))
        .hasCauseInstanceOf(BusinessException.class)
        .hasMessageContaining("Haus Parallel 2025");
    assertThat(
            jdbc.queryForObject(
                "SELECT param_value FROM system_parameter WHERE param_key = ?", String.class, KEY))
        .isEqualTo(originalValue);
  }

  private void updateAsAdmin(long version) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "boss", "n/a", AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
    try {
      service.update(KEY, "0:0,12:50", version);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private static void waitFor(CountDownLatch latch) {
    try {
      if (!latch.await(20, TimeUnit.SECONDS)) {
        throw new IllegalStateException("test latch not released");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
