package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link LeaseWriteService} with a commit after every call, as in the application: version raises
 * and deferred constraints only happen at commit, which a {@code @Transactional} test never
 * reaches. Drafts, plus one active lease whose change is rejected, so no {@link LeaseChangedEvent}
 * starts other modules' listeners.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Sql("/lease/lease-write-commit.sql")
@Sql(
    scripts = "/lease/lease-write-commit-cleanup.sql",
    executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
@WithMockUser(roles = "CLERK")
class LeaseWriteServiceCommitTests {

  private static final LocalDate START = LocalDate.of(2027, 1, 1);
  private static final long CLARA = 8621;

  /** Created by a test, removed by the cleanup script. */
  private static final long PAUL = 8622;

  @Autowired LeaseWriteService writes;
  @Autowired PartyChangeService partyChanges;
  @Autowired LeaseService leases;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;

  private static LeaseData garagesWithAdditionalRent(String rentFirst, String rentSecond) {
    return new LeaseData(
        LeaseType.GARAGE_PARKING,
        START,
        null,
        null,
        List.of(new LeasePartyData(CLARA, PartyRole.MAIN_TENANT)),
        List.of(
            new LeaseUnitData(8611L, null, Money.of(rentFirst)),
            new LeaseUnitData(8612L, null, Money.of(rentSecond))),
        new ConditionData(
            Money.of("0"), Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("10")), 1));
  }

  private long committedVersion(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  @Test
  @DisplayName("F-85: the version returned after each save is the committed one")
  void returnedVersionIsCommittedVersion() {
    LeaseSaveResult first = writes.saveDraft(null, null, garagesWithAdditionalRent("45", "30"));
    long id = first.lease().id();
    assertThat(first.version()).isEqualTo(committedVersion(id));

    LeaseSaveResult second =
        writes.saveDraft(id, first.version(), garagesWithAdditionalRent("50", "30"));
    assertThat(second.version()).isEqualTo(committedVersion(id));

    LeaseSaveResult third =
        writes.saveDraft(id, second.version(), garagesWithAdditionalRent("55", "35"));
    assertThat(third.version()).isEqualTo(committedVersion(id)).isGreaterThan(second.version());
  }

  @Test
  @DisplayName(
      "F-10: additional rent on two units, replaced in a stored draft, survives the commit")
  void additionalRentOnTwoUnitsReplaced() {
    LeaseSaveResult first = writes.saveDraft(null, null, garagesWithAdditionalRent("45", "30"));
    long id = first.lease().id();

    writes.saveDraft(id, first.version(), garagesWithAdditionalRent("50", "35"));

    assertThat(
            jdbc.queryForList(
                "SELECT lu.rental_unit_id, rc.monthly_amount FROM rent_component rc"
                    + " JOIN condition_period cp ON cp.id = rc.condition_period_id"
                    + " JOIN lease_unit lu ON lu.id = rc.lease_unit_id"
                    + " WHERE cp.lease_id = ? ORDER BY lu.rental_unit_id",
                id))
        .extracting(r -> r.get("rental_unit_id"), r -> r.get("monthly_amount").toString())
        .containsExactly(tuple(8611L, "50.00"), tuple(8612L, "35.00"));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM condition_period WHERE lease_id = ?", Integer.class, id))
        .isEqualTo(1);
    assertThat(leases.findById(id).orElseThrow().draft()).isTrue();
    assertThat(leases.rentComponentsFor(id, YearMonth.of(2027, 1)))
        .as("drafts have no charges")
        .isEmpty();
  }

  @Test
  @DisplayName(
      "F-82: a lease saved while a deletion run anonymizes its party waits and is then rejected")
  void concurrentAnonymizationRejectsLease() throws Exception {
    CountDownLatch anonymizing = new CountDownLatch(1);
    CountDownLatch commit = new CountDownLatch(1);
    SecurityContext clerk = SecurityContextHolder.getContext();
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      // the deletion run holds the person row (FOR NO KEY UPDATE, as PersonService.anonymize does)
      // until it commits; that lock does not block the FK check of lease_party
      Future<?> run =
          executor.submit(() ->
              tx.executeWithoutResult(status -> {
                jdbc.queryForList("SELECT id FROM person WHERE id = ? FOR NO KEY UPDATE", CLARA);
                jdbc.update("UPDATE person SET anonymized_on = CURRENT_DATE WHERE id = ?", CLARA);
                anonymizing.countDown();
                await(commit);
              }));
      assertThat(anonymizing.await(10, TimeUnit.SECONDS)).isTrue();
      Future<LeaseSaveResult> save =
          executor.submit(() -> {
            SecurityContextHolder.setContext(clerk);
            return writes.saveDraft(null, null, garagesWithAdditionalRent("45", "30"));
          });

      // release only once the save really waits for a row lock: otherwise a late start would just
      // read the committed anonymization and the test would pass even without the lock
      awaitBlockedOnLock();
      assertThat(save.isDone()).as("the lease waits for the deletion run").isFalse();
      commit.countDown();
      run.get(10, TimeUnit.SECONDS);
      assertThatThrownBy(() -> save.get(10, TimeUnit.SECONDS))
          .hasCauseInstanceOf(BusinessException.class)
          .hasMessageContaining("Die gewählte Person existiert nicht.");
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM lease_party WHERE person_id = ?", Integer.class, CLARA))
          .isZero();
    } finally {
      commit.countDown();
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName(
      "F-82: a party added while a deletion run anonymizes the person waits and is then rejected")
  void concurrentAnonymizationRejectsAddedParty() throws Exception {
    jdbc.update(
        "INSERT INTO person (id, first_name, last_name) OVERRIDING SYSTEM VALUE"
            + " VALUES (?, 'Paul', 'Partei')",
        PAUL);
    long leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date, draft)"
                + " VALUES ('V-2027-901', 'GARAGE_PARKING', ?, FALSE) RETURNING id",
            Long.class,
            START);
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from) VALUES (?, 8611, 1, ?)",
        leaseId,
        START);
    jdbc.update(
        "INSERT INTO condition_period (lease_id, valid_from, household_size, change_reason)"
            + " VALUES (?, ?, 0, 'NEW_LEASE')",
        leaseId,
        START);
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (?, ?, 'MAIN_TENANT', ?)",
        leaseId,
        CLARA,
        START);
    long version = committedVersion(leaseId);

    CountDownLatch anonymizing = new CountDownLatch(1);
    CountDownLatch commit = new CountDownLatch(1);
    SecurityContext clerk = SecurityContextHolder.getContext();
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<?> run =
          executor.submit(() ->
              tx.executeWithoutResult(status -> {
                jdbc.queryForList("SELECT id FROM person WHERE id = ? FOR NO KEY UPDATE", PAUL);
                jdbc.update("UPDATE person SET anonymized_on = CURRENT_DATE WHERE id = ?", PAUL);
                anonymizing.countDown();
                await(commit);
              }));
      assertThat(anonymizing.await(10, TimeUnit.SECONDS)).isTrue();
      Future<LeaseSaveResult> add =
          executor.submit(() -> {
            SecurityContextHolder.setContext(clerk);
            return partyChanges.addParty(
                leaseId, version, new LeasePartyData(PAUL, PartyRole.CO_TENANT), START);
          });

      awaitBlockedOnLock();
      assertThat(add.isDone()).as("adding the party waits for the deletion run").isFalse();
      commit.countDown();
      run.get(10, TimeUnit.SECONDS);
      assertThatThrownBy(() -> add.get(10, TimeUnit.SECONDS))
          .hasCauseInstanceOf(BusinessException.class)
          .hasMessageContaining("Die gewählte Person existiert nicht.");
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM lease_party WHERE person_id = ?", Integer.class, PAUL))
          .isZero();
    } finally {
      commit.countDown();
      executor.shutdownNow();
    }
  }

  /** Waits until another backend of this database waits for a lock (the save on the person). */
  private void awaitBlockedOnLock() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (System.nanoTime() < deadline) {
      Integer waiting =
          jdbc.queryForObject(
              "SELECT count(*) FROM pg_stat_activity WHERE datname = current_database()"
                  + " AND wait_event_type = 'Lock' AND query ILIKE '%from person%'",
              Integer.class);
      if (waiting != null && waiting > 0) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("the lease save never waited for the person lock");
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
