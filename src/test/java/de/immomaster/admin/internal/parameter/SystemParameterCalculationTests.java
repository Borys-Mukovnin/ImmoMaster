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
 * because the lock and the check work across transactions; the data is removed afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SystemParameterCalculationTests {

  private static final String KEY = "costs.co2-tiers";

  @Autowired SystemParameterService service;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;

  private long propertyId;
  private String originalValue;

  @BeforeEach
  void setUp() {
    originalValue =
        jdbc.queryForObject(
            "SELECT param_value FROM system_parameter WHERE param_key = ?", String.class, KEY);
    DeletionTestData data = new DeletionTestData(jdbc);
    propertyId = data.property("Haus Parallel");
    data.period(propertyId, 2025, "OPEN", null);
  }

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM settlement_period WHERE property_id = ?", propertyId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    jdbc.update(
        "UPDATE system_parameter SET param_value = ? WHERE param_key = ?", originalValue, KEY);
  }

  @Test
  @DisplayName("2.3.3: changing the CO2 tiers waits for a running calculation and is then refused")
  void changeWaitsForRunningCalculation() throws Exception {
    long version =
        jdbc.queryForObject(
            "SELECT version FROM system_parameter WHERE param_key = ?", Long.class, KEY);
    CountDownLatch running = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // stands for a calculation run: settlement's lock held shared, CALCULATED at its commit
    CompletableFuture<Void> run =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              jdbc.queryForList("SELECT pg_advisory_xact_lock_shared(42001, 0)");
              running.countDown();
              waitFor(finish);
              jdbc.update(
                  "UPDATE settlement_period SET status = 'CALCULATED' WHERE property_id = ?",
                  propertyId);
            }));
    CompletableFuture<Void> change;
    try {
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      change = CompletableFuture.runAsync(() -> updateAsAdmin(version));
      await()
          .atMost(Duration.ofSeconds(10))
          .until(() ->
              jdbc.queryForObject(
                      "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                          + " AND datname = current_database() AND pid <> pg_backend_pid()"
                          + " AND query ILIKE '%pg_advisory_xact_lock(%'",
                      Integer.class)
                  > 0);
      assertThat(change.isDone()).as("the change waits for the run").isFalse();
    } finally {
      finish.countDown();
    }
    run.get(10, TimeUnit.SECONDS);

    assertThatThrownBy(() -> change.get(10, TimeUnit.SECONDS))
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
