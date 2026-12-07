package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * The settlement entities map the baseline schema plus the release-number migration (Hibernate
 * validates it at startup). Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class SettlementPersistenceTests {

  static final EnumSet<SettlementStatus> LOCKED =
      EnumSet.of(SettlementStatus.RELEASED, SettlementStatus.CLOSED);

  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository parties;
  @Autowired SettlementLineRepository lines;

  private long propertyId;
  private long leaseId;
  private long costItemId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('V-TEST-1', 'RESIDENTIAL', DATE '2020-01-01') RETURNING id",
            Long.class);
    costItemId =
        jdbc.queryForObject(
            "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name)"
                + " SELECT ?, 2025, (SELECT id FROM cost_type WHERE betrkv_number = 2),"
                + " (SELECT id FROM allocation_key WHERE code = 'NHN'), 'Wasser' RETURNING id",
            Long.class,
            propertyId);
  }

  private void flushAndClear() {
    em.flush();
    em.clear();
  }

  private SettlementPeriod newPeriod(int year) {
    return periods.save(new SettlementPeriod(propertyId, year, DateRange.ofYear(year)));
  }

  private static int release(SettlementPeriod period) {
    period.setStatus(SettlementStatus.CALCULATED);
    period.recordControlTotals(true);
    return period.markReleased(Instant.now(), "clerk");
  }

  private PartySettlement newParty(SettlementPeriod period) {
    int year = period.getYear();
    return parties.save(
        new PartySettlement(
            period,
            leaseId,
            DateRange.of(LocalDate.of(year, 8, 1), LocalDate.of(year, 12, 31)),
            153,
            Money.of("696.95"),
            Money.of("900.00"),
            Money.of("900.00"),
            Money.of("203.05")));
  }

  @Test
  @DisplayName("F-40: a period starts OPEN with release number 0 and round-trips")
  void periodRoundTrip() {
    SettlementPeriod period = newPeriod(2025);
    flushAndClear();

    SettlementPeriod loaded = periods.findByPropertyIdAndYear(propertyId, 2025).orElseThrow();
    assertThat(loaded.getStatus()).isEqualTo(SettlementStatus.OPEN);
    assertThat(loaded.getReleaseNumber()).isZero();
    assertThat(loaded.getPeriod()).isEqualTo(DateRange.ofYear(2025));
    assertThat(loaded.getPropertyId()).isEqualTo(propertyId);
    assertThat(loaded.getYear()).isEqualTo(2025);
    assertThat(loaded.getReleasedAt()).isNull();
    assertThat(loaded.getId()).isEqualTo(period.getId());
    assertThat(periods.findByPropertyIdOrderByYearDesc(propertyId)).hasSize(1);
  }

  @Test
  @DisplayName("F-40: only one period per property and year")
  void uniquePerPropertyAndYear() {
    newPeriod(2025);
    assertThatThrownBy(
            () -> {
              newPeriod(2025);
              em.flush();
            })
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  /**
   * Sets all four CO2 columns; a failing statement aborts the test transaction, so one per test.
   */
  private int storeCo2Split(boolean recorded, BigDecimal landlordSharePercent) {
    long id = newPeriod(2025).getId();
    em.flush();
    return jdbc.update(
        "UPDATE settlement_period SET co2_split_recorded = ?, co2_amount = 100.00,"
            + " co2_emissions_kg = 2000, co2_specific_emissions = 20, co2_landlord_share_percent = ?"
            + " WHERE id = ?",
        recorded,
        landlordSharePercent,
        id);
  }

  @Test
  @DisplayName("R-09: a stored CO2 split needs the recorded flag of a calculation")
  void co2SplitNeedsRecordedFlag() {
    assertThatThrownBy(() -> storeCo2Split(false, new BigDecimal("40.00")))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("R-09: a stored CO2 split is all or nothing (not three of four values)")
  void co2SplitAllOrNothing() {
    assertThatThrownBy(() -> storeCo2Split(true, null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("R-09: a complete CO2 split of a recorded calculation is accepted")
  void co2SplitComplete() {
    assertThat(storeCo2Split(true, new BigDecimal("40.00"))).isOne();
  }

  @Test
  @DisplayName("R-09: a CO2 split that the columns would round is refused, not stored rounded")
  void co2SplitNotRounded() {
    Co2CostSplit split =
        Co2CostSplit.of(
            propertyId,
            2025,
            Money.of("100.00"),
            new BigDecimal("2000"),
            new BigDecimal("20"),
            new BigDecimal("15.125"));
    assertThatThrownBy(() -> StoredCo2Split.of(split))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("15.125");
  }

  /** Sets the heating split columns; a failing statement aborts the test transaction. */
  private int storeHeatingSplit(boolean recorded, String share, String key) {
    long id = newPeriod(2025).getId();
    em.flush();
    return jdbc.update(
        "UPDATE settlement_period SET heating_split_recorded = ?, heating_fuel_costs = 2000,"
            + " heating_ancillary_costs = 689.53, heating_consumption_share = ?::numeric,"
            + " heating_base_cost_key = ? WHERE id = ?",
        recorded,
        share,
        key,
        id);
  }

  @Test
  @DisplayName("R-07: a stored heating split needs the recorded flag of a calculation")
  void heatingSplitNeedsRecordedFlag() {
    assertThatThrownBy(() -> storeHeatingSplit(false, "70", "AGT"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("R-07: a stored heating split is all or nothing (not three of four values)")
  void heatingSplitAllOrNothing() {
    assertThatThrownBy(() -> storeHeatingSplit(true, "70", null))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("BR-07: a stored consumption share lies between 50 and 70 %")
  void heatingSplitShareRange() {
    assertThatThrownBy(() -> storeHeatingSplit(true, "75", "AGT"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("E-06: the stored base-cost key is AGT or NHN")
  void heatingSplitBaseKey() {
    assertThatThrownBy(() -> storeHeatingSplit(true, "70", "MSE"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  @DisplayName("R-07: a complete heating split of a recorded calculation is accepted")
  void heatingSplitComplete() {
    assertThat(storeHeatingSplit(true, "62.5", "NHN")).isOne();
  }

  @Test
  @DisplayName("R-07: a heating split that the columns would round is refused, not stored rounded")
  void heatingSplitNotRounded() {
    HeatingCostSplit split =
        HeatingCostSplit.of(
            propertyId,
            2025,
            Money.of("1000.123456789012"),
            Money.ZERO,
            BigDecimal.valueOf(70),
            AllocationMethod.AGT);
    assertThatThrownBy(() -> StoredHeatingSplit.of(split))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("1000.123456789012");
  }

  @Test
  @DisplayName("F-46/F-25: each release increments the release number and records who and when")
  void releaseNumber() {
    SettlementPeriod period = newPeriod(2025);
    Instant now = Instant.parse("2026-03-01T10:00:00Z");
    // 2.3.3: only a CALCULATED period can be released; RELEASED is never set directly
    assertThatThrownBy(() -> period.markReleased(now, "clerk"))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> period.setStatus(SettlementStatus.RELEASED))
        .isInstanceOf(IllegalArgumentException.class);
    period.setStatus(SettlementStatus.CALCULATED);
    // R-13 / UC-10 4b: violated control totals block the release
    assertThatThrownBy(() -> period.markReleased(now, "clerk"))
        .isInstanceOf(IllegalStateException.class);
    period.recordControlTotals(true);
    assertThat(period.markReleased(now, "clerk")).isEqualTo(1);
    // a second release without reopen and recalculation would create a second booking key
    assertThatThrownBy(() -> period.markReleased(now, "clerk"))
        .isInstanceOf(IllegalStateException.class);
    flushAndClear();

    SettlementPeriod loaded = periods.findById(period.getId()).orElseThrow();
    assertThat(loaded.getStatus()).isEqualTo(SettlementStatus.RELEASED);
    assertThat(loaded.getReleasedAt()).isEqualTo(now);
    assertThat(loaded.getReleasedBy()).isEqualTo("clerk");
    assertThat(loaded.getReleaseNumber()).isEqualTo(1);

    assertThat(loaded.isControlTotalsPassed()).isTrue();
    loaded.setStatus(SettlementStatus.OPEN); // reopened by the admin
    assertThat(loaded.isControlTotalsPassed()).isFalse();
    loaded.setStatus(SettlementStatus.CALCULATED); // recalculated
    loaded.recordControlTotals(true);
    assertThat(loaded.markReleased(now.plusSeconds(60), "admin")).isEqualTo(2);
  }

  @Test
  @DisplayName("F-46/BR-08: released and closed periods lock their days; open periods do not")
  void lockQueries() {
    SettlementPeriod period = newPeriod(2025);
    LocalDate june = LocalDate.of(2025, 6, 1);
    assertThat(periods.existsCovering(propertyId, june, LOCKED)).isFalse();

    release(period);
    flushAndClear();
    assertThat(periods.existsCovering(propertyId, june, LOCKED)).isTrue();
    // open-ended ranges (SettlementLock.isLocked with a range without end)
    assertThat(periods.existsFrom(propertyId, LocalDate.of(2025, 12, 31), LOCKED)).isTrue();
    assertThat(periods.existsFrom(propertyId, LocalDate.of(2026, 1, 1), LOCKED)).isFalse();
    assertThat(periods.existsCovering(propertyId, LocalDate.of(2026, 1, 1), LOCKED)).isFalse();
    assertThat(periods.existsCovering(propertyId + 1, june, LOCKED)).isFalse();
    assertThat(
            periods.existsOverlapping(
                propertyId, LocalDate.of(2024, 12, 1), LocalDate.of(2025, 1, 1), LOCKED))
        .isTrue();
    assertThat(
            periods.existsOverlapping(
                propertyId, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), LOCKED))
        .isFalse();
    assertThat(periods.findByStatusInOrderByPeriodEndAsc(LOCKED)).hasSize(1);
    assertThat(SettlementStatus.CLOSED.isLocked()).isTrue();
    assertThat(SettlementStatus.CALCULATED.isLocked()).isFalse();
  }

  @Test
  @DisplayName("R-11/R-12: party settlement round-trips; balance must be VZ_IST − cost share")
  void partySettlement() {
    SettlementPeriod period = newPeriod(2025);
    PartySettlement party = newParty(period);
    // F-46: no letter before the release; its version is the period's release number
    assertThatThrownBy(() -> party.recordLetter("x.pdf", 1))
        .isInstanceOf(IllegalStateException.class);
    release(period);
    assertThatThrownBy(() -> party.recordLetter("x.pdf", 2))
        .isInstanceOf(IllegalArgumentException.class);
    party.recordLetter("letters/2025/V-TEST-1-v1.pdf", 1);
    flushAndClear();

    PartySettlement loaded =
        parties.findBySettlementPeriodIdAndLeaseId(period.getId(), leaseId).orElseThrow();
    assertThat(loaded.getUsagePeriod())
        .isEqualTo(DateRange.of(LocalDate.of(2025, 8, 1), LocalDate.of(2025, 12, 31)));
    assertThat(loaded.getUsageDays()).isEqualTo(153);
    assertThat(loaded.getCostShare()).isEqualTo(Money.of("696.95"));
    assertThat(loaded.getPrepaymentPaid()).isEqualTo(Money.of("900"));
    assertThat(loaded.getPrepaymentDue()).isEqualTo(Money.of("900"));
    assertThat(loaded.getBalance()).isEqualTo(Money.of("203.05"));
    assertThat(loaded.getPdfPath()).isEqualTo("letters/2025/V-TEST-1-v1.pdf");
    assertThat(loaded.getLetterVersion()).isEqualTo(1);
    assertThat(loaded.getLeaseId()).isEqualTo(leaseId);
    assertThat(loaded.getSettlementPeriod().getId()).isEqualTo(period.getId());
    assertThat(parties.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId())).hasSize(1);
    assertThat(loaded.getCreatedAt()).isNotNull();
    assertThat(loaded.getCreatedBy()).isEqualTo("system");
    assertThat(loaded.getModifiedBy()).isEqualTo("system");
    assertThat(loaded.getModifiedAt()).isNotNull();
  }

  @Test
  @DisplayName("R-11/R-12: inconsistent party settlements are rejected")
  void partySettlementGuards() {
    SettlementPeriod period = newPeriod(2025);
    DateRange usage = DateRange.of(LocalDate.of(2025, 8, 1), LocalDate.of(2025, 12, 31));
    Money paid = Money.of("900");
    // balance does not match R-11
    assertThatThrownBy(() ->
            new PartySettlement(
                period, leaseId, usage, 153, Money.of("700"), paid, paid, Money.of("100")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("R-11");
    // not rounded to cents
    assertThatThrownBy(() ->
            new PartySettlement(
                period, leaseId, usage, 153, Money.of("700.001"), paid, paid, Money.of("199.999")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cents");
    // more usage days than the usage period has
    assertThatThrownBy(() ->
            new PartySettlement(
                period, leaseId, usage, 154, Money.of("700"), paid, paid, Money.of("200")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new PartySettlement(
                period,
                leaseId,
                DateRange.from(LocalDate.of(2025, 8, 1)),
                153,
                Money.of("700"),
                paid,
                paid,
                Money.of("200")))
        .isInstanceOf(IllegalArgumentException.class);
    // usage period outside the settlement period
    assertThatThrownBy(() ->
            new PartySettlement(
                period,
                leaseId,
                DateRange.of(LocalDate.of(2024, 12, 1), LocalDate.of(2025, 1, 31)),
                62,
                Money.of("700"),
                paid,
                paid,
                Money.of("200")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("within the settlement period");
    assertThatThrownBy(
            () -> new SettlementPeriod(propertyId, 2025, DateRange.from(LocalDate.of(2025, 1, 1))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName(
      "R-06/R-12: settlement lines keep unrounded shares; results of a period can be replaced")
  void linesAndReplace() {
    SettlementPeriod period = newPeriod(2025);
    PartySettlement party = newParty(period);
    lines.save(
        new SettlementLine(
            party,
            costItemId,
            new BigDecimal("2675"),
            new BigDecimal("14202"),
            new BigDecimal("191.4012111111")));
    flushAndClear();

    List<SettlementLine> loaded = lines.findByPartySettlementIdOrderByCostItemIdAsc(party.getId());
    assertThat(loaded)
        .singleElement()
        .satisfies(l -> {
          assertThat(l.getShareAmount()).isEqualByComparingTo("191.4012111111");
          assertThat(l.getPartyUnits()).isEqualByComparingTo("2675");
          assertThat(l.getTotalUnits()).isEqualByComparingTo("14202");
          assertThat(l.getCostItemId()).isEqualTo(costItemId);
          assertThat(l.getPartySettlement().getId()).isEqualTo(party.getId());
        });
    assertThat(lines.findByPeriodId(period.getId())).hasSize(1);

    // replace results: lines first, then party settlements, through entity deletes (audited)
    lines.deleteAll(lines.findByPeriodId(period.getId()));
    parties.deleteAll(parties.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()));
    flushAndClear();
    assertThat(parties.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId())).isEmpty();

    assertThatThrownBy(() ->
            new SettlementLine(
                party, costItemId, new BigDecimal("2"), BigDecimal.ONE, BigDecimal.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new SettlementLine(
                party, costItemId, new BigDecimal("-1"), BigDecimal.ONE, BigDecimal.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-82: the latest released settlement of a lease is found")
  void releasedSettlementOfLease() {
    SettlementPeriod older = newPeriod(2024);
    SettlementPeriod newer = newPeriod(2025);
    newParty(older);
    newParty(newer);
    release(older);
    release(newer);
    flushAndClear();
    assertThat(parties.findReleasedByLeaseIdNewestFirst(leaseId))
        .extracting(p -> p.getSettlementPeriod().getYear())
        .containsExactly(2025, 2024);

    // reopening 2025 (back to OPEN) removes it, although its release number stays 1
    periods
        .findByPropertyIdAndYear(propertyId, 2025)
        .orElseThrow()
        .setStatus(SettlementStatus.OPEN);
    flushAndClear();
    assertThat(parties.findReleasedByLeaseIdNewestFirst(leaseId))
        .extracting(p -> p.getSettlementPeriod().getYear())
        .containsExactly(2024);
  }

  @Test
  @DisplayName("F-85: saving increments the version used for optimistic locking")
  void versionIncrements() {
    SettlementPeriod period = newPeriod(2025);
    flushAndClear();
    SettlementPeriod loaded = periods.findById(period.getId()).orElseThrow();
    long before = loaded.getVersion();
    loaded.setStatus(SettlementStatus.CALCULATED);
    flushAndClear();
    assertThat(periods.findById(period.getId()).orElseThrow().getVersion()).isEqualTo(before + 1);
  }
}
