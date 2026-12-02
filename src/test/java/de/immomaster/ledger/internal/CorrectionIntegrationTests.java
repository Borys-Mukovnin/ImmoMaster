package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/** F-11/F-20 corrections on {@code ledger/corrections.sql}; "today" is 15.01.2026. Rolled back. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, CorrectionIntegrationTests.FixedClock.class})
@Transactional
@RecordApplicationEvents
@Sql("/ledger/corrections.sql")
class CorrectionIntegrationTests {

  private static final long LEASE = 8221;
  private static final LocalDate TODAY = LocalDate.of(2026, 1, 15);
  private static final YearMonth NOV = YearMonth.of(2025, 11);
  private static final YearMonth DEC = YearMonth.of(2025, 12);

  /** Fixed "today" so the due dates of corrections are predictable. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2026-01-15T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired CorrectionService corrections;
  @Autowired MonthlyChargeService monthlyCharges;
  @Autowired ChargeRepository charges;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @Autowired EntityManager em;
  @MockitoBean SettlementLock settlementLock;

  @BeforeEach
  void chargesUpToDecember() {
    monthlyCharges.generateFor(LEASE, DEC);
  }

  @Test
  @DisplayName("F-20/T-17: rent 360 -> 385 from 01.11. entered later books +25 for Nov and Dec")
  void t17EnteredAfterCharges() {
    raiseBaseRentFromNovember();

    assertThat(corrections.apply(LEASE, LocalDate.of(2025, 11, 1))).isEqualTo(2);

    assertThat(ofOrigin(ChargeOrigin.CORRECTION))
        .extracting(Charge::getMonth, Charge::getChargeType, Charge::getAmount, Charge::getDueDate)
        .containsExactly(
            tuple(NOV, ChargeType.BASE_RENT, Money.of("25"), TODAY),
            tuple(DEC, ChargeType.BASE_RENT, Money.of("25"), TODAY));
    assertThat(baseRentUpTo(DEC)).as("360 x 2 + 385 x 2").isEqualTo(Money.of("1490"));
    assertThat(ofOrigin(ChargeOrigin.MONTHLY))
        .as("MONTHLY charges are never changed")
        .filteredOn(c -> c.getMonth().equals(NOV) && c.getChargeType() == ChargeType.BASE_RENT)
        .extracting(Charge::getAmount)
        .containsExactly(Money.of("360"));
    assertThat(events.stream(LedgerChangedEvent.class))
        .contains(new LedgerChangedEvent(LEASE, NOV), new LedgerChangedEvent(LEASE, DEC));
  }

  @Test
  @DisplayName("F-20: processing the same change twice books no extra corrections")
  void idempotent() {
    raiseBaseRentFromNovember();
    corrections.apply(LEASE, LocalDate.of(2025, 11, 1));
    int count = charges.findByLease(LEASE).size();

    assertThat(corrections.apply(LEASE, LocalDate.of(2025, 11, 1))).isZero();
    assertThat(charges.findByLease(LEASE)).hasSize(count);
  }

  @Test
  @DisplayName("F-20/BR-09: an earlier end date books negative corrections for the months after it")
  void endDateMovedEarlier() {
    jdbc.update("UPDATE lease SET end_date = '2025-11-15' WHERE id = ?", LEASE);
    leaseChangedElsewhere();

    corrections.apply(LEASE, LocalDate.of(2025, 11, 15));

    // November: 15/30 remain (180 base, 65 prepayment); December: nothing.
    assertThat(ofOrigin(ChargeOrigin.CORRECTION))
        .extracting(Charge::getMonth, Charge::getChargeType, Charge::getAmount)
        .containsExactly(
            tuple(NOV, ChargeType.BASE_RENT, Money.of("-180")),
            tuple(NOV, ChargeType.PREPAYMENT_OPERATING, Money.of("-65")),
            tuple(DEC, ChargeType.BASE_RENT, Money.of("-360")),
            tuple(DEC, ChargeType.PREPAYMENT_OPERATING, Money.of("-130")));
    assertThat(charges.findByLease(LEASE)).noneMatch(c -> c.getMonth().isAfter(DEC));
  }

  @Test
  @DisplayName("F-20: missing later months are caught up after the corrections")
  void missingMonthsCaughtUp() {
    assertThat(corrections.apply(LEASE, LocalDate.of(2026, 1, 1))).isZero();

    assertThat(charges.findByLease(LEASE))
        .anyMatch(c -> c.getMonth().equals(YearMonth.of(2026, 1)));
  }

  @Test
  @DisplayName("F-20: settlement lines (closing of open prepayments) are not undone by corrections")
  void settlementLinesAreNotRent() {
    jdbc.update(
        "INSERT INTO charge (lease_id, month, due_date, charge_type, amount, origin,"
            + " settlement_period_id, release_number)"
            + " VALUES (?, '2025-12-01', '2026-07-31', 'PREPAYMENT_OPERATING', -130, 'SETTLEMENT',"
            + " 1, 1)",
        LEASE);

    assertThat(corrections.apply(LEASE, LocalDate.of(2025, 11, 1))).isZero();
  }

  @Test
  @DisplayName("BR-08: no correction inside a released settlement period (logged as error)")
  void lockedPeriod() {
    when(settlementLock.isLocked(eq(8201L), any(DateRange.class))).thenReturn(true);
    raiseBaseRentFromNovember();

    assertThat(corrections.apply(LEASE, LocalDate.of(2025, 11, 1))).isZero();
    assertThat(ofOrigin(ChargeOrigin.CORRECTION)).isEmpty();
  }

  private void raiseBaseRentFromNovember() {
    jdbc.update("UPDATE condition_period SET valid_to = '2025-10-31' WHERE id = 8231");
    jdbc.update(
        "INSERT INTO condition_period (id, lease_id, valid_from, household_size, change_reason)"
            + " OVERRIDING SYSTEM VALUE VALUES (8232, ?, '2025-11-01', 1, 'RENT_CHANGE')",
        LEASE);
    jdbc.update(
        "INSERT INTO rent_component (condition_period_id, component_type, monthly_amount) VALUES"
            + " (8232, 'BASE_RENT', 385), (8232, 'PREPAYMENT_OPERATING', 130)");
    leaseChangedElsewhere();
  }

  /** The lease change comes from another transaction in reality: drop what this one cached. */
  private void leaseChangedElsewhere() {
    em.flush();
    em.clear();
  }

  private List<Charge> ofOrigin(ChargeOrigin origin) {
    return charges.findByLease(LEASE).stream().filter(c -> c.getOrigin() == origin).toList();
  }

  private Money baseRentUpTo(YearMonth last) {
    return Money.sum(
        charges.findByLease(LEASE).stream()
            .filter(c -> c.getChargeType() == ChargeType.BASE_RENT && !c.getMonth().isAfter(last))
            .map(Charge::getAmount)
            .toList());
  }
}
