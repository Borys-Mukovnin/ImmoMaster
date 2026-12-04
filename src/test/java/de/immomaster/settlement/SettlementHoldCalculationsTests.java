package de.immomaster.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec 2.3.3: another module that changes calculation input holds calculations until it commits.
 * Commits for real (no data is written), because the lock lives as long as a transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SettlementHoldCalculationsTests {

  @Autowired SettlementService settlements;
  @Autowired SettlementCalculationService calculation;
  @Autowired TransactionTemplate tx;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("2.3.3: a calculation run waits until the transaction holding calculations ends")
  void calculationWaitsForHolder() throws Exception {
    CountDownLatch held = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    CompletableFuture<Void> holder =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              settlements.holdCalculations();
              held.countDown();
              waitFor(finish);
            }));
    CompletableFuture<Void> calculating;
    try {
      assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
      calculating = CompletableFuture.runAsync(this::calculateAsClerk);
      awaitWaitingFor("pg_advisory_xact_lock_shared");
      assertThat(calculating.isDone()).as("the run waits for the holder").isFalse();
    } finally {
      finish.countDown();
    }
    holder.get(10, TimeUnit.SECONDS);
    // the run goes on after the commit; period -1 does not exist
    assertThatThrownBy(() -> calculating.get(10, TimeUnit.SECONDS))
        .hasCauseInstanceOf(BusinessException.class)
        .hasMessageContaining("Die Abrechnungsperiode wurde nicht gefunden.");
  }

  @Test
  @DisplayName("2.3.3: holding calculations waits until a running calculation has committed")
  void holderWaitsForRunningCalculation() throws Exception {
    CountDownLatch running = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // stands for a run: the same lock, held shared (CalculationLock is internal)
    CompletableFuture<Void> run =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              jdbc.queryForList("SELECT pg_advisory_xact_lock_shared(42001, 0)");
              running.countDown();
              waitFor(finish);
            }));
    CompletableFuture<Void> holder;
    try {
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      holder =
          CompletableFuture.runAsync(
              () -> tx.executeWithoutResult(s -> settlements.holdCalculations()));
      awaitWaitingFor("pg_advisory_xact_lock(");
      assertThat(holder.isDone()).as("the holder waits for the run").isFalse();
    } finally {
      finish.countDown();
    }
    run.get(10, TimeUnit.SECONDS);
    holder.get(10, TimeUnit.SECONDS);
  }

  /** Waits until another session of this database waits for a lock in a query like the given. */
  private void awaitWaitingFor(String query) {
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() ->
            jdbc.queryForObject(
                    "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                        + " AND datname = current_database() AND pid <> pg_backend_pid()"
                        + " AND query ILIKE ?",
                    Integer.class,
                    "%" + query + "%")
                > 0);
  }

  @Test
  @DisplayName("2.3.3: holding calculations needs the caller's transaction")
  void needsTransaction() {
    assertThatThrownBy(() -> settlements.holdCalculations())
        .isInstanceOf(IllegalTransactionStateException.class);
  }

  private void calculateAsClerk() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "clerk", "n/a", AuthorityUtils.createAuthorityList("ROLE_CLERK")));
    try {
      calculation.calculate(-1, 0);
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
