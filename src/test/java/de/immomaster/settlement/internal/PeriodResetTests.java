package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Spec 2.3.3: a change of the input data resets a CALCULATED period to OPEN and discards its
 * results. Tests the reset rules directly; {@link PeriodResetListenerTests} covers the event
 * wiring. Each test is rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class PeriodResetTests {

  @Autowired PeriodResetService reset;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository partySettlements;
  @Autowired SettlementLineRepository lines;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  private long propertyId;
  private long otherPropertyId;
  private long leaseId;
  private long costItemId;

  @BeforeEach
  void setUp() {
    propertyId = insertProperty("A");
    otherPropertyId = insertProperty("B");
    leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-RESET-1', 'RESIDENTIAL', DATE '2020-01-01') RETURNING id",
            Long.class);
    costItemId =
        jdbc.queryForObject(
            "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
                + " SELECT ?, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 2),"
                + " (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser' RETURNING id",
            Long.class,
            propertyId);
  }

  private long insertProperty(String name) {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES (?, 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
        Long.class,
        name);
  }

  /** A period of the property with the given status; CALCULATED and later ones have results. */
  private SettlementPeriod period(long property, int year, SettlementStatus status) {
    SettlementPeriod period =
        periods.save(new SettlementPeriod(property, year, DateRange.ofYear(year)));
    if (status != SettlementStatus.OPEN) {
      period.setStatus(SettlementStatus.CALCULATED);
      PartySettlement party =
          partySettlements.save(
              new PartySettlement(
                  period,
                  leaseId,
                  DateRange.ofYear(year),
                  (int) DateRange.ofYear(year).days(),
                  Money.of("100.00"),
                  Money.of("120.00"),
                  Money.of("120.00"),
                  Money.of("20.00")));
      lines.save(
          new SettlementLine(
              party, costItemId, BigDecimal.ONE, new BigDecimal("4"), new BigDecimal("25")));
    }
    if (status == SettlementStatus.RELEASED || status == SettlementStatus.CLOSED) {
      period.recordControlTotals(true);
      period.markReleased(Instant.now(), "clerk");
    }
    if (status == SettlementStatus.CLOSED) {
      period.setStatus(SettlementStatus.CLOSED);
    }
    em.flush();
    return period;
  }

  /** A CALCULATED period without a settlement of the test lease. */
  private SettlementPeriod calculatedWithoutLease(long property, int year) {
    SettlementPeriod period =
        periods.save(new SettlementPeriod(property, year, DateRange.ofYear(year)));
    period.setStatus(SettlementStatus.CALCULATED);
    em.flush();
    return period;
  }

  private SettlementStatus statusOf(SettlementPeriod period) {
    em.flush();
    em.clear();
    return periods.findById(period.getId()).orElseThrow().getStatus();
  }

  private boolean hasResults(SettlementPeriod period) {
    return !partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()).isEmpty()
        || !lines.findByPeriodId(period.getId()).isEmpty();
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: a cost data change resets the CALCULATED period of that year and drops results")
  void costDataResetsCalculatedPeriod() {
    SettlementPeriod calculated = period(propertyId, 2025, SettlementStatus.CALCULATED);
    SettlementPeriod otherYear = period(propertyId, 2024, SettlementStatus.CALCULATED);
    SettlementPeriod otherProperty = period(otherPropertyId, 2025, SettlementStatus.CALCULATED);

    assertThat(reset.costDataChanged(propertyId, 2025)).isEqualTo(1);

    assertThat(statusOf(calculated)).isEqualTo(SettlementStatus.OPEN);
    assertThat(hasResults(calculated)).isFalse();
    assertThat(statusOf(otherYear)).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(hasResults(otherYear)).isTrue();
    assertThat(statusOf(otherProperty)).isEqualTo(SettlementStatus.CALCULATED);
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: OPEN stays OPEN; RELEASED and CLOSED periods are never touched (F-46)")
  void lockedAndOpenPeriodsUnchanged() {
    SettlementPeriod open = period(propertyId, 2023, SettlementStatus.OPEN);
    SettlementPeriod released = period(propertyId, 2024, SettlementStatus.RELEASED);
    SettlementPeriod closed = period(propertyId, 2025, SettlementStatus.CLOSED);

    assertThat(reset.costDataChanged(propertyId, 2023)).isZero();
    assertThat(reset.costDataChanged(propertyId, 2024)).isZero();
    assertThat(reset.leaseChanged(leaseId, propertyId, LocalDate.of(2020, 1, 1))).isZero();
    assertThat(reset.ledgerChanged(leaseId, YearMonth.of(2025, 3))).isZero();

    assertThat(statusOf(open)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(released)).isEqualTo(SettlementStatus.RELEASED);
    assertThat(hasResults(released)).isTrue();
    assertThat(statusOf(closed)).isEqualTo(SettlementStatus.CLOSED);
    assertThat(hasResults(closed)).isTrue();
  }

  @Test
  @DisplayName("F-40 / 2.3.3: handling the same change twice has no further effect (idempotent)")
  void idempotent() {
    SettlementPeriod calculated = period(propertyId, 2025, SettlementStatus.CALCULATED);
    assertThat(reset.costDataChanged(propertyId, 2025)).isEqualTo(1);
    em.flush();
    long version = periods.findById(calculated.getId()).orElseThrow().getVersion();
    assertThat(reset.costDataChanged(propertyId, 2025)).isZero();
    em.flush();
    assertThat(periods.findById(calculated.getId()).orElseThrow().getVersion()).isEqualTo(version);
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: a lease change resets the CALCULATED periods of its property from that day on")
  void leaseChangeResetsFromAffectedDay() {
    SettlementPeriod before = period(propertyId, 2024, SettlementStatus.CALCULATED);
    SettlementPeriod after = period(propertyId, 2025, SettlementStatus.CALCULATED);
    SettlementPeriod otherProperty = calculatedWithoutLease(otherPropertyId, 2025);

    assertThat(reset.leaseChanged(leaseId, propertyId, LocalDate.of(2025, 4, 1))).isEqualTo(1);

    assertThat(statusOf(before)).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(statusOf(after)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(otherProperty)).isEqualTo(SettlementStatus.CALCULATED);
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: a lease change without property uses the periods that settle the lease")
  void leaseChangeWithoutProperty() {
    SettlementPeriod settled = period(propertyId, 2025, SettlementStatus.CALCULATED);
    SettlementPeriod older = period(propertyId, 2024, SettlementStatus.CALCULATED);
    assertThat(reset.leaseChanged(leaseId, null, LocalDate.of(2025, 1, 1))).isEqualTo(1);
    assertThat(statusOf(settled)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(older)).isEqualTo(SettlementStatus.CALCULATED);
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: a lease moved to another property also resets the period that settled it")
  void leaseMovedToOtherProperty() {
    // the lease was settled for property A; the event carries its new property B
    SettlementPeriod oldProperty = period(propertyId, 2025, SettlementStatus.CALCULATED);
    SettlementPeriod newProperty = calculatedWithoutLease(otherPropertyId, 2025);

    assertThat(reset.leaseChanged(leaseId, otherPropertyId, LocalDate.of(2025, 4, 1))).isEqualTo(2);
    assertThat(statusOf(oldProperty)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(newProperty)).isEqualTo(SettlementStatus.OPEN);
  }

  @Test
  @DisplayName(
      "F-40 / 2.3.3: a ledger change resets the CALCULATED periods that settle the lease that month")
  void ledgerChange() {
    SettlementPeriod y2024 = period(propertyId, 2024, SettlementStatus.CALCULATED);
    SettlementPeriod y2025 = period(propertyId, 2025, SettlementStatus.CALCULATED);

    assertThat(reset.ledgerChanged(leaseId, YearMonth.of(2025, 3))).isEqualTo(1);
    assertThat(statusOf(y2025)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(y2024)).isEqualTo(SettlementStatus.CALCULATED);
    // another lease without a settlement in the period changes nothing
    assertThat(reset.ledgerChanged(-1, YearMonth.of(2024, 3))).isZero();
  }

  @Test
  @DisplayName(
      "R-07 / 2.3.3: a change of the property or a rental unit resets every CALCULATED period of"
          + " the property; RELEASED, CLOSED and other properties stay")
  void masterDataChange() {
    SettlementPeriod y2024 = period(propertyId, 2024, SettlementStatus.CALCULATED);
    SettlementPeriod y2025 = period(propertyId, 2025, SettlementStatus.CALCULATED);
    SettlementPeriod released = period(propertyId, 2023, SettlementStatus.RELEASED);
    SettlementPeriod closed = period(propertyId, 2022, SettlementStatus.CLOSED);
    SettlementPeriod open = period(propertyId, 2026, SettlementStatus.OPEN);
    SettlementPeriod otherProperty = period(otherPropertyId, 2025, SettlementStatus.CALCULATED);

    assertThat(reset.masterDataChanged(propertyId)).isEqualTo(2);

    assertThat(statusOf(y2024)).isEqualTo(SettlementStatus.OPEN);
    assertThat(hasResults(y2024)).isFalse();
    assertThat(statusOf(y2025)).isEqualTo(SettlementStatus.OPEN);
    assertThat(hasResults(y2025)).isFalse();
    assertThat(statusOf(released)).isEqualTo(SettlementStatus.RELEASED);
    assertThat(hasResults(released)).isTrue();
    assertThat(statusOf(closed)).isEqualTo(SettlementStatus.CLOSED);
    assertThat(statusOf(open)).isEqualTo(SettlementStatus.OPEN);
    assertThat(statusOf(otherProperty)).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(hasResults(otherProperty)).isTrue();
    // handled again (redelivery): nothing left to reset
    assertThat(reset.masterDataChanged(propertyId)).isZero();
  }
}
