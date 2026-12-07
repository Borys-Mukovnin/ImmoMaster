package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemDetails;
import de.immomaster.costs.CostItemService;
import de.immomaster.ledger.LedgerService;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * Release and reopen of a settlement period with the real ledger and lock (F-46, F-25, BR-08, T-14,
 * T-28), on {@code settlement/release.sql}. "Today" is 15.07.2026, so balances are due on
 * 14.08.2026. Rolled back.
 */
@SpringBootTest
@Import({TestcontainersConfiguration.class, SettlementReleaseTests.FixedClock.class})
@Transactional
@RecordApplicationEvents
@Sql("/settlement/release.sql")
@WithMockUser(username = "clerk", roles = "CLERK")
class SettlementReleaseTests {

  private static final long PROPERTY = 9301;
  private static final long LEASE = 9321;
  private static final long OTHER_LEASE = 9322;
  private static final LocalDate DUE = LocalDate.of(2026, 8, 14);

  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2026-07-15T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired SettlementReleaseService release;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PeriodResetService reset;
  @Autowired PartySettlementRepository partySettlements;
  @Autowired SettlementLock lock;
  @Autowired LedgerService ledger;
  @Autowired CostItemService costItems;

  /**
   * Everything here runs in one rolled-back transaction, so the resets after its own changes (and
   * after a release's bookings) never run, and their publications would block the next release. The
   * pending check is tested with real commits in {@link PeriodResetListenerTests}.
   */
  @MockitoBean PendingInputResets pendingResets;

  @Autowired EntityManager em;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  private SettlementPeriod period;

  @BeforeEach
  void openPeriod2025() {
    period = periods.save(new SettlementPeriod(PROPERTY, 2025, DateRange.ofYear(2025)));
  }

  /**
   * Stores a calculation: a result with the given cost share (VZ_IST 900) for LEASE and the other
   * leases.
   */
  private void calculate(String costShare, boolean controlTotalsPassed, long... otherLeases) {
    settle(LEASE, costShare);
    for (long lease : otherLeases) {
      settle(lease, costShare);
    }
    PeriodStatusTransitions.change(period, SettlementStatus.CALCULATED);
    period.recordControlTotals(controlTotalsPassed);
    em.flush();
  }

  private PartySettlement settle(long lease, String costShare) {
    Money share = Money.of(costShare);
    Money paid = Money.of("900");
    return partySettlements.save(
        new PartySettlement(
            period,
            lease,
            DateRange.ofYear(2025),
            365,
            share,
            paid,
            Money.of("1200"),
            paid.minus(share)));
  }

  private SettlementPeriod reload() {
    em.flush();
    em.clear();
    period = periods.findById(period.getId()).orElseThrow();
    return period;
  }

  private Money owed(LocalDate at) {
    return owed(LEASE, at);
  }

  private Money owed(long lease, LocalDate at) {
    return ledger.arrearsFor(lease, at).total();
  }

  private List<AuditEvent> audits(String action) {
    return events.stream(AuditEvent.class).filter(e -> e.action().equals(action)).toList();
  }

  @Test
  @DisplayName("F-46/F-25/T-14: release locks the period and books share 1,000 − VZ_IST 900 as 100")
  void releaseBooksReceivable() {
    calculate("1000", true);

    assertThat(release.release(period.getId(), period.getVersion())).isEqualTo(1);

    SettlementPeriod released = reload();
    assertThat(released.getStatus()).isEqualTo(SettlementStatus.RELEASED);
    assertThat(released.getReleaseNumber()).isEqualTo(1);
    assertThat(released.getReleasedBy()).isEqualTo("clerk");
    assertThat(released.getReleasedAt()).isEqualTo(Instant.parse("2026-07-15T10:00:00Z"));
    assertThat(owed(DUE.minusDays(1))).as("due 30 days after the release").isEqualTo(Money.ZERO);
    assertThat(owed(DUE)).as("T-14: receivable 100.00 € in the ledger").isEqualTo(Money.of("100"));
    assertThat(audits(SettlementReleaseServiceImpl.RELEASED_ACTION))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.objectId()).isEqualTo(String.valueOf(period.getId()));
          assertThat(e.actor()).isEqualTo("clerk");
          assertThat(e.details()).containsEntry("releaseNumber", "1");
        });
  }

  @Test
  @DisplayName("R-13/UC-10 4b: violated control totals block the release; nothing is booked")
  void controlTotalsBlockRelease() {
    calculate("1000", false);

    assertThatThrownBy(() -> release.release(period.getId(), period.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Kontrollsummen");

    assertThat(reload().getStatus()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(owed(DUE)).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-46: only a CALCULATED period can be released, with the version the user saw")
  void releaseOnlyCalculated() {
    assertThatThrownBy(() -> release.release(period.getId(), period.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("„Offen“");
    calculate("1000", true);
    assertThatThrownBy(() -> release.release(period.getId(), period.getVersion() - 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> release.release(-1, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @DisplayName("BR-08: the days of a released period are locked, other days and periods are not")
  void lockCoversReleasedDays() {
    calculate("1000", true);
    assertThat(lock.isLocked(PROPERTY, LocalDate.of(2025, 6, 1))).as("CALCULATED").isFalse();

    release.release(period.getId(), period.getVersion());

    assertThat(lock.isLocked(PROPERTY, LocalDate.of(2025, 1, 1))).isTrue();
    assertThat(lock.isLocked(PROPERTY, LocalDate.of(2025, 12, 31))).isTrue();
    assertThat(lock.isLocked(PROPERTY, LocalDate.of(2026, 1, 1))).isFalse();
    assertThat(lock.isLocked(PROPERTY + 1, LocalDate.of(2025, 6, 1))).isFalse();
    assertThat(lock.isLocked(PROPERTY, DateRange.from(LocalDate.of(2025, 12, 1)))).isTrue();
    assertThat(lock.isLocked(PROPERTY, DateRange.from(LocalDate.of(2026, 1, 1)))).isFalse();
    assertThat(
            lock.isLocked(
                PROPERTY, DateRange.of(LocalDate.of(2024, 12, 1), LocalDate.of(2025, 1, 1))))
        .isTrue();
  }

  @Test
  @DisplayName("F-46: the results are frozen; input changes no longer reset a released period")
  void resultsFrozen() {
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    reload();

    // input changes (2.3.3) leave the released period and its results alone
    assertThat(reset.costDataChanged(PROPERTY, 2025)).isZero();
    assertThat(reset.leaseChanged(LEASE, PROPERTY, LocalDate.of(2025, 1, 1))).isZero();
    assertThat(reset.ledgerChanged(LEASE, YearMonth.of(2025, 6))).isZero();
    assertThat(reload().getStatus()).isEqualTo(SettlementStatus.RELEASED);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()))
        .singleElement()
        .extracting(PartySettlement::getBalance)
        .isEqualTo(Money.of("-100"));
    // and no new results can be added
    assertThatThrownBy(() -> settle(OTHER_LEASE, "500")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  @WithMockUser(username = "boss", roles = "MANAGEMENT")
  @DisplayName("F-46: management may only read; a release is denied")
  void releaseDeniedForManagement() {
    calculate("1000", true);

    assertThatThrownBy(() -> release.release(period.getId(), period.getVersion()))
        .isInstanceOf(AccessDeniedException.class);
    assertThat(reload().getStatus()).isEqualTo(SettlementStatus.CALCULATED);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("F-25/F-46: a re-release reverses the booking of a lease that is no longer settled")
  void reReleaseReversesDroppedLease() {
    calculate("1000", true, OTHER_LEASE);
    long dropped =
        partySettlements
            .findBySettlementPeriodIdAndLeaseId(period.getId(), OTHER_LEASE)
            .orElseThrow()
            .getId();
    release.release(period.getId(), period.getVersion());
    assertThat(owed(OTHER_LEASE, DUE)).isEqualTo(Money.of("100"));
    // Envers writes its history at commit, which a rolled-back test never reaches: add the row the
    // first calculation would have left
    int rev = jdbc.queryForObject("SELECT COALESCE(MAX(rev), 0) + 1 FROM revinfo", Integer.class);
    jdbc.update("INSERT INTO revinfo (rev, revtstmp) VALUES (?, 0)", rev);
    jdbc.update(
        "INSERT INTO party_settlement_aud (id, rev, revtype, settlement_period_id, lease_id)"
            + " VALUES (?, ?, 0, ?, ?)",
        dropped,
        rev,
        period.getId(),
        OTHER_LEASE);
    release.reopen(
        period.getId(), "Mieter 2 gehört nicht in die Abrechnung", reload().getVersion());
    reload();
    calculate("1000", true);

    assertThat(release.release(period.getId(), period.getVersion())).isEqualTo(2);

    assertThat(owed(OTHER_LEASE, DUE)).as("booking reversed").isEqualTo(Money.ZERO);
    assertThat(owed(LEASE, DUE)).as("unchanged").isEqualTo(Money.of("100"));
  }

  @Test
  @DisplayName("F-46: only an administrator can reopen")
  void reopenAdminOnly() {
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    long version = reload().getVersion();

    assertThatThrownBy(() -> release.reopen(period.getId(), "Fehler", version))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("F-46: reopen needs a reason and a released or closed period")
  void reopenValidation() {
    assertThatThrownBy(() -> release.reopen(period.getId(), "Fehler", period.getVersion()))
        .as("OPEN")
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("„Offen“");
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    long version = reload().getVersion();

    assertThatThrownBy(() -> release.reopen(period.getId(), "  ", version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Begründung");
    assertThatThrownBy(() -> release.reopen(period.getId(), "x".repeat(501), version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("500");
    assertThat(reload().getStatus()).isEqualTo(SettlementStatus.RELEASED);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName(
      "F-46/F-81: reopen sets OPEN, discards results, unlocks the days and logs the reason")
  void reopen() {
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());

    release.reopen(period.getId(), " Beleg Hausmeister fehlte ", reload().getVersion());

    SettlementPeriod reopened = reload();
    assertThat(reopened.getStatus()).isEqualTo(SettlementStatus.OPEN);
    assertThat(reopened.isControlTotalsPassed()).isFalse();
    assertThat(reopened.getReleaseNumber()).as("kept for the next release").isEqualTo(1);
    assertThat(reopened.getReleasedBy()).as("kept until the next release").isEqualTo("admin");
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()))
        .isEmpty();
    assertThat(lock.isLocked(PROPERTY, LocalDate.of(2025, 6, 1))).isFalse();
    assertThat(owed(DUE)).as("the booking stays until the next release").isEqualTo(Money.of("100"));
    assertThat(audits(SettlementReleaseServiceImpl.REOPENED_ACTION))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.actor()).isEqualTo("admin");
          assertThat(e.details())
              .containsEntry("reason", "Beleg Hausmeister fehlte")
              .containsEntry("fromStatus", "RELEASED");
        });
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("F-46/UC-10 5a: a closed period can be reopened too (decision 2026-12-03)")
  void reopenClosed() {
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    PeriodStatusTransitions.change(reload(), SettlementStatus.CLOSED);
    em.flush();

    release.reopen(period.getId(), "Fehler nach Versand", period.getVersion());

    assertThat(reload().getStatus()).isEqualTo(SettlementStatus.OPEN);
    assertThat(audits(SettlementReleaseServiceImpl.REOPENED_ACTION))
        .singleElement()
        .extracting(e -> e.details().get("fromStatus"))
        .isEqualTo("CLOSED");
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("F-46/F-25: a re-release gets the next number and books only the difference")
  void reReleaseBooksDifference() {
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    release.reopen(period.getId(), "Nachtrag", reload().getVersion());
    reload();
    calculate("1050", true);

    assertThat(release.release(period.getId(), period.getVersion())).isEqualTo(2);

    assertThat(owed(DUE)).as("100 + difference 50").isEqualTo(Money.of("150"));
  }

  @Test
  @DisplayName("F-25: the Envers history yields every lease the period ever settled")
  void leasesEverSettled() {
    int rev = jdbc.queryForObject("SELECT COALESCE(MAX(rev), 0) + 1 FROM revinfo", Integer.class);
    jdbc.update("INSERT INTO revinfo (rev, revtstmp) VALUES (?, 0), (?, 0)", rev, rev + 1);
    // OTHER_LEASE was settled by an earlier calculation and deleted again (a delete row keeps only
    // the ID); LEASE is settled now
    jdbc.update(
        "INSERT INTO party_settlement_aud (id, rev, revtype, settlement_period_id, lease_id)"
            + " VALUES (-1, ?, 0, ?, ?), (-1, ?, 2, NULL, NULL), (-2, ?, 0, ?, ?)",
        rev,
        period.getId(),
        OTHER_LEASE,
        rev + 1,
        rev + 1,
        period.getId(),
        LEASE);

    assertThat(partySettlements.findLeaseIdsEverSettled(period.getId()))
        .containsExactlyInAnyOrder(LEASE, OTHER_LEASE);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("T-28: a change in released 2025 is rejected; after reopen with reason it works")
  void t28ChangeAfterReopen() {
    long water =
        jdbc.queryForObject("SELECT id FROM cost_type WHERE betrkv_number = 2", Long.class);
    long key = jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'NHN'", Long.class);
    CostItemData data = new CostItemData(water, key, "Wasser", null, null, null, null);
    long item = costItems.create(PROPERTY, 2025, data);
    calculate("1000", true);
    release.release(period.getId(), period.getVersion());
    CostItemData changed = new CostItemData(water, key, "Wasser 2025", null, null, null, null);
    long itemVersion = costItems.findById(item).map(CostItemDetails::version).orElseThrow();

    assertThatThrownBy(() -> costItems.update(item, changed, itemVersion))
        .isInstanceOf(SettlementPeriodLockedException.class);

    release.reopen(period.getId(), "Beleg Wasser korrigieren", reload().getVersion());
    costItems.update(item, changed, itemVersion);

    assertThat(costItems.findById(item).orElseThrow().data().name()).isEqualTo("Wasser 2025");
    assertThat(audits(SettlementReleaseServiceImpl.REOPENED_ACTION)).hasSize(1);
  }
}
