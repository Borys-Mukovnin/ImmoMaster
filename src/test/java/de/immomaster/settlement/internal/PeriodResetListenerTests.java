package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementStatus;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.core.EventPublicationRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec 2.3.3: the listeners react to events after the publishing transaction commits, so this test
 * commits for real and removes its data afterwards.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class PeriodResetListenerTests {

  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate tx;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository partySettlements;
  @Autowired JdbcTemplate jdbc;
  @Autowired CalculationLock lock;
  @Autowired SettlementCalculationService calculation;
  @Autowired SettlementReleaseService release;
  @Autowired PendingInputResets pendingResets;
  @Autowired EventPublicationRepository publicationRegistry;

  private long propertyId;
  private long periodId;
  private Long leaseId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Listener', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    periodId =
        tx.execute(status -> {
          SettlementPeriod period = new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025));
          period.setStatus(SettlementStatus.CALCULATED);
          return periods.save(period).getId();
        });
  }

  @AfterEach
  void cleanUp() {
    // Envers delete rows keep only the id, so party settlement audit rows are matched by id
    String partyIds =
        "SELECT id FROM party_settlement_aud WHERE settlement_period_id = ?"
            + " UNION SELECT id FROM party_settlement WHERE settlement_period_id = ?";
    List<Integer> revs =
        jdbc.queryForList(
            "SELECT rev FROM settlement_period_aud WHERE id = ?"
                + " UNION SELECT rev FROM party_settlement_aud WHERE id IN ("
                + partyIds
                + ")",
            Integer.class,
            periodId,
            periodId,
            periodId);
    jdbc.update(
        "DELETE FROM party_settlement_aud WHERE id IN (" + partyIds + ")", periodId, periodId);
    jdbc.update("DELETE FROM party_settlement WHERE settlement_period_id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period_aud WHERE id = ?", periodId);
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    if (leaseId != null) {
      jdbc.update("DELETE FROM lease WHERE id = ?", leaseId);
    }
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    for (Integer rev : revs) {
      jdbc.update("DELETE FROM revinfo WHERE rev = ?", rev);
    }
  }

  private SettlementStatus status() {
    return periods.findById(periodId).orElseThrow().getStatus();
  }

  private void setCalculated() {
    tx.executeWithoutResult(
        s -> periods.findById(periodId).orElseThrow().setStatus(SettlementStatus.CALCULATED));
  }

  @Test
  @DisplayName("F-40 / 2.3.3: a committed cost data or lease change resets the CALCULATED period")
  void eventsResetAfterCommit() {
    tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);

    setCalculated();
    tx.executeWithoutResult(
        s -> events.publishEvent(new LeaseChangedEvent(-1, propertyId, LocalDate.of(2025, 6, 1))));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(status()).isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "R-07 / 2.3.3: a committed change of the property or of a rental unit resets the CALCULATED"
          + " period")
  void masterDataEventsResetAfterCommit() {
    tx.executeWithoutResult(s -> events.publishEvent(new PropertyChangedEvent(propertyId)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);

    setCalculated();
    tx.executeWithoutResult(s -> events.publishEvent(new RentalUnitChangedEvent(-1, propertyId)));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
  }

  @Test
  @DisplayName("F-40 / 2.3.3: a committed ledger change resets the period that settles the lease")
  void ledgerEventResetsAfterCommit() {
    leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-LISTENER-1', 'RESIDENTIAL', DATE '2020-01-01') RETURNING id",
            Long.class);
    tx.executeWithoutResult(s ->
        partySettlements.save(
            new PartySettlement(
                periods.findById(periodId).orElseThrow(),
                leaseId,
                DateRange.ofYear(2025),
                (int) DateRange.ofYear(2025).days(),
                Money.of("100.00"),
                Money.of("120.00"),
                Money.of("120.00"),
                Money.of("20.00"))));

    tx.executeWithoutResult(
        s -> events.publishEvent(new LedgerChangedEvent(leaseId, YearMonth.of(2025, 3))));
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId)).isEmpty();
  }

  /** Waits until another transaction waits for a lock in a statement containing the given text. */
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
  @DisplayName(
      "F-42 / 2.3.3: an input change committed while a calculation runs resets the period once"
          + " the run"
          + " has committed, instead of being lost")
  void inputChangeDuringCalculation() throws Exception {
    tx.executeWithoutResult(
        s -> periods.findById(periodId).orElseThrow().setStatus(SettlementStatus.OPEN));
    long before = periods.findById(periodId).orElseThrow().getVersion();
    CountDownLatch running = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // stands for a run that has read the old data and commits CALCULATED later
    CompletableFuture<Void> run =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              lock.forCalculation();
              running.countDown();
              waitFor(finish);
              periods.findById(periodId).orElseThrow().setStatus(SettlementStatus.CALCULATED);
            }));
    try {
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));
      awaitWaitingFor("pg_advisory_xact_lock(");
    } finally {
      finish.countDown();
    }
    run.get(10, TimeUnit.SECONDS);

    // CALCULATED by the run, then OPEN again by the reset
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> periods.findById(periodId).orElseThrow().getVersion() == before + 2);
    assertThat(status()).isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "F-42 / 2.3.3: a calculation run waits for a reset that is going on before it reads data")
  void calculationWaitsForReset() throws Exception {
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    CompletableFuture<Void> resetting =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              lock.forInputChange();
              locked.countDown();
              waitFor(finish);
            }));
    CompletableFuture<Void> calculating = null;
    try {
      assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
      calculating =
          CompletableFuture.runAsync(() -> {
            SecurityContextHolder.getContext()
                .setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                        "clerk", "n/a", AuthorityUtils.createAuthorityList("ROLE_CLERK")));
            try {
              calculation.calculate(-1, 0);
            } finally {
              SecurityContextHolder.clearContext();
            }
          });
      awaitWaitingFor("pg_advisory_xact_lock_shared(");
      assertThat(calculating.isDone()).as("the run waits for the reset").isFalse();
    } finally {
      finish.countDown();
    }
    resetting.get(10, TimeUnit.SECONDS);
    CompletableFuture<Void> run = calculating;
    assertThatThrownBy(() -> run.get(10, TimeUnit.SECONDS))
        .hasCauseInstanceOf(BusinessException.class);
  }

  /** Runs as a clerk on this thread. */
  private static <T> T asClerk(Supplier<T> action) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                "clerk", "n/a", AuthorityUtils.createAuthorityList("ROLE_CLERK")));
    try {
      return action.get();
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  @Test
  @DisplayName(
      "F-46 / 2.3.3: a release is refused while the reset of a committed input change is pending")
  void releaseRefusedWhileResetPending() throws Exception {
    tx.executeWithoutResult(
        s -> periods.findById(periodId).orElseThrow().recordControlTotals(true));
    long version = periods.findById(periodId).orElseThrow().getVersion();
    CountDownLatch running = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // a calculation run that keeps the reset waiting, so its publication stays pending
    CompletableFuture<Void> run =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              lock.forCalculation();
              running.countDown();
              waitFor(finish);
            }));
    try {
      assertThat(running.await(10, TimeUnit.SECONDS)).isTrue();
      tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));

      assertThatThrownBy(() -> asClerk(() -> release.release(periodId, version)))
          .isInstanceOf(BusinessException.class)
          .hasMessageContaining("Gerade werden Datenänderungen verarbeitet");
      assertThat(status()).isEqualTo(SettlementStatus.CALCULATED);
    } finally {
      finish.countDown();
    }
    run.get(10, TimeUnit.SECONDS);
    // the change is handled after all
    await().atMost(Duration.ofSeconds(10)).until(() -> status() == SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "F-46 / 2.3.3: a reset that meets a release going on waits for it, leaves the released period"
          + " alone and logs a warning (decision #264: window accepted for R1, made visible)")
  void resetWaitsForReleaseGoingOn(CapturedOutput output) throws Exception {
    CountDownLatch releasing = new CountDownLatch(1);
    CountDownLatch finish = new CountDownLatch(1);
    // stands for a release that has updated the period and commits later
    CompletableFuture<Void> released =
        CompletableFuture.runAsync(() ->
            tx.executeWithoutResult(s -> {
              jdbc.update(
                  "UPDATE settlement_period SET status = 'RELEASED', released_at = now(),"
                      + " released_by = 'clerk', version = version + 1 WHERE id = ?",
                  periodId);
              releasing.countDown();
              waitFor(finish);
            }));
    try {
      assertThat(releasing.await(10, TimeUnit.SECONDS)).isTrue();
      tx.executeWithoutResult(s -> events.publishEvent(new CostDataChangedEvent(propertyId, 2025)));
      awaitWaitingFor("from settlement_period");
    } finally {
      finish.countDown();
    }
    released.get(10, TimeUnit.SECONDS);

    // the publication is completed: the change is handled, not left failing on the version
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> !pendingResets.anyFor(periods.findById(periodId).orElseThrow()));
    assertThat(status()).isEqualTo(SettlementStatus.RELEASED);
    assertThat(
            publicationRegistry.findByStatus(EventPublication.Status.FAILED).stream()
                .filter(p -> new CostDataChangedEvent(propertyId, 2025).equals(p.getEvent())))
        .as("the reset completed instead of failing")
        .isEmpty();
    assertThat(output.getAll())
        .contains("Settlement period " + periodId + " became RELEASED while the reset");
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
