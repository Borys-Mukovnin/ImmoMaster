package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.DateRange;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class UsageSegmentsTest {

  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);
  private final SettlementEngine engine = new SettlementEngine();

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  private static DateRange range(String from, String to) {
    return to == null ? DateRange.from(d(from)) : DateRange.of(d(from), d(to));
  }

  private static EngineUnit apartment(long id, String area) {
    return EngineUnit.of(id, UnitType.APARTMENT, new BigDecimal(area));
  }

  private static EngineLeaseUnit leaseUnit(long leaseId, long unitId, String share, DateRange r) {
    return new EngineLeaseUnit(leaseId * 100 + unitId, leaseId, unitId, new BigDecimal(share), r);
  }

  private static EngineConditionPeriod condition(long leaseId, DateRange r, int persons) {
    return new EngineConditionPeriod(leaseId, r, persons);
  }

  private SettlementResult run(
      List<EngineUnit> units, List<EngineLeaseUnit> leaseUnits, List<EngineConditionPeriod> c) {
    return engine.calculate(SettlementInput.occupancy(1, YEAR_2025, units, leaseUnits, c));
  }

  @Test
  @DisplayName("R-01/T-29: Tage_P is 365 for 2025 and 366 for the leap year 2028")
  void periodDays() {
    assertThat(engine.periodDays(YEAR_2025)).isEqualTo(365);
    assertThat(engine.periodDays(DateRange.ofYear(2028))).isEqualTo(366);
    SettlementResult result =
        engine.calculate(
            SettlementInput.occupancy(1, DateRange.ofYear(2028), List.of(), List.of(), List.of()));
    assertThat(result.periodDays()).isEqualTo(366);
    assertThat(result.segments()).isEmpty();
  }

  @Test
  @DisplayName("T-29: a full-year lease with apartment and garage in 2028 has 366 of 366 days")
  void fullYearLeapYearLeaseCountsDaysOnce() {
    DateRange year2028 = DateRange.ofYear(2028);
    SettlementResult result =
        engine.calculate(
            SettlementInput.occupancy(
                1,
                year2028,
                List.of(apartment(1, "79"), EngineUnit.of(2, UnitType.GARAGE, BigDecimal.ZERO)),
                List.of(
                    leaseUnit(4, 1, "1", range("2020-01-01", null)),
                    leaseUnit(4, 2, "1", range("2020-01-01", null))),
                List.of(condition(4, range("2020-01-01", null), 2))));

    assertThat(result.segmentsOf(4)).extracting(UsageSegment::days).containsExactly(366L, 366L);
    assertThat(result.usageDays(4)).isEqualTo(366);
    assertThat(result.usageDays(99)).isZero();
  }

  @Test
  @DisplayName("T-01: Mietgemeinschaft13 01.01.–31.07. = 212 days, Mieter15 01.08.–31.12. = 153")
  void tenantChangeOnOneUnit() {
    long mg13 = 13;
    long m15 = 15;
    SettlementResult result =
        run(
            List.of(apartment(1, "79")),
            List.of(
                leaseUnit(mg13, 1, "1", range("2020-05-01", "2025-07-31")),
                leaseUnit(m15, 1, "1", range("2025-08-01", null))),
            List.of(
                condition(mg13, range("2020-05-01", null), 2),
                condition(m15, range("2025-08-01", null), 1)));

    assertThat(result.segmentsOf(mg13))
        .singleElement()
        .satisfies(s -> {
          assertThat(s.days()).isEqualTo(212);
          assertThat(s.range()).isEqualTo(range("2025-01-01", "2025-07-31"));
          assertThat(s.householdSize()).isEqualTo(2);
        });
    assertThat(result.segmentsOf(m15))
        .singleElement()
        .extracting(UsageSegment::days)
        .isEqualTo(153L);
    assertThat(result.vacancySegments()).isEmpty();
  }

  @Test
  @DisplayName("T-01: Mieter12 304 + 61 and Mieter4 120 + 245 days with a condition change")
  void conditionChangesSplitSegments() {
    long m12 = 12;
    long m4 = 4;
    SettlementResult result =
        run(
            List.of(apartment(1, "60"), apartment(2, "79")),
            List.of(
                leaseUnit(m12, 1, "1", range("2019-01-01", null)),
                leaseUnit(m4, 2, "1", range("2018-03-01", null))),
            List.of(
                condition(m12, range("2019-01-01", "2025-10-31"), 1),
                condition(m12, range("2025-11-01", null), 2),
                condition(m4, range("2018-03-01", "2025-04-30"), 2),
                condition(m4, range("2025-05-01", null), 1)));

    assertThat(result.segmentsOf(m12)).extracting(UsageSegment::days).containsExactly(304L, 61L);
    assertThat(result.segmentsOf(m12))
        .extracting(UsageSegment::householdSize)
        .containsExactly(1, 2);
    assertThat(result.segmentsOf(m4)).extracting(UsageSegment::days).containsExactly(120L, 245L);
  }

  @Test
  @DisplayName("E-04/T-01: a one-day usage counts as 1 day, the rest of the year is vacancy")
  void oneDayUsage() {
    SettlementResult result =
        run(
            List.of(apartment(1, "50")),
            List.of(leaseUnit(7, 1, "1", range("2025-06-15", "2025-06-15"))),
            List.of(condition(7, range("2025-06-15", "2025-06-15"), 1)));

    assertThat(result.segmentsOf(7)).singleElement().extracting(UsageSegment::days).isEqualTo(1L);
    assertThat(result.vacancySegments())
        .extracting(UsageSegment::range)
        .containsExactly(range("2025-01-01", "2025-06-14"), range("2025-06-16", "2025-12-31"));
    assertThat(result.vacancySegments())
        .allSatisfy(s -> {
          assertThat(s.isVacancy()).isTrue();
          assertThat(s.householdSize()).isZero();
          assertThat(s.share()).isEqualByComparingTo("1");
          assertThat(s.leaseUnitId()).isNull();
        });
  }

  @Test
  @DisplayName("R-02: free shares become vacancy; equal free shares in a row are merged")
  void partialSharesAndMerging() {
    // Garage: lease 1 uses half until June, lease 2 half from July; the other half stays free.
    SettlementResult result =
        run(
            List.of(EngineUnit.of(9, UnitType.GARAGE, BigDecimal.ZERO)),
            List.of(
                leaseUnit(1, 9, "0.5", range("2025-01-01", "2025-06-30")),
                leaseUnit(2, 9, "0.5", range("2025-07-01", "2025-12-31"))),
            List.of(condition(1, range("2025-01-01", null), 1), condition(2, YEAR_2025, 1)));

    assertThat(result.vacancySegments())
        .singleElement()
        .satisfies(s -> {
          assertThat(s.range()).isEqualTo(YEAR_2025);
          assertThat(s.share()).isEqualByComparingTo("0.5");
        });
    assertThat(result.segmentsOf(1))
        .singleElement()
        .extracting(UsageSegment::share)
        .isEqualTo(new BigDecimal("0.5"));
  }

  @Test
  @DisplayName("R-02: vacancy only within the unit's availability; leases outside P are ignored")
  void availabilityAndLeasesOutsidePeriod() {
    EngineUnit newUnit =
        new EngineUnit(1, UnitType.APARTMENT, new BigDecimal("40"), range("2025-04-01", null));
    EngineUnit demolished =
        new EngineUnit(
            2, UnitType.APARTMENT, new BigDecimal("40"), range("2010-01-01", "2024-12-31"));
    SettlementResult result =
        run(
            List.of(newUnit, demolished),
            List.of(leaseUnit(3, 1, "1", range("2026-01-01", null))),
            List.of(condition(3, range("2026-01-01", null), 1)));

    assertThat(result.segmentsOf(3)).isEmpty();
    assertThat(result.vacancySegments())
        .singleElement()
        .satisfies(s -> {
          assertThat(s.rentalUnitId()).isEqualTo(1);
          assertThat(s.range()).isEqualTo(range("2025-04-01", "2025-12-31"));
        });
  }

  @Test
  @DisplayName("R-02: segments are ordered by rental unit, start date, lease; vacancy after leases")
  void ordering() {
    SettlementResult result =
        run(
            List.of(apartment(2, "50"), apartment(1, "50")),
            List.of(
                leaseUnit(5, 2, "1", range("2025-01-01", "2025-03-31")),
                leaseUnit(4, 1, "0.5", YEAR_2025),
                leaseUnit(3, 1, "0.5", YEAR_2025)),
            List.of(
                condition(5, YEAR_2025, 1),
                condition(4, YEAR_2025, 1),
                condition(3, YEAR_2025, 1)));

    assertThat(result.segments())
        .extracting(s -> s.rentalUnitId() + ":" + s.leaseId())
        .containsExactly("1:3", "1:4", "2:5", "2:null");
  }

  @Test
  @DisplayName("R-02: inconsistent input is rejected with a clear message")
  void rejectsInconsistentInput() {
    List<EngineUnit> units = List.of(apartment(1, "50"));
    // unknown rental unit
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 99, "1", YEAR_2025)),
                List.of(condition(1, YEAR_2025, 1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown rental unit 99");
    // gap in condition periods
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 1, "1", YEAR_2025)),
                List.of(condition(1, range("2025-02-01", null), 1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("condition period");
    // overlapping condition periods
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 1, "1", YEAR_2025)),
                List.of(condition(1, YEAR_2025, 1), condition(1, range("2025-06-01", null), 2))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("condition period");
    // shares above 1
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 1, "1", YEAR_2025), leaseUnit(2, 1, "0.5", YEAR_2025)),
                List.of(condition(1, YEAR_2025, 1), condition(2, YEAR_2025, 1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("exceed 1");
    // a gap and an overlap of equal length must not cancel out: June twice, December missing
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 1, "1", YEAR_2025)),
                List.of(
                    condition(1, range("2025-01-01", "2025-06-30"), 1),
                    condition(1, range("2025-06-01", "2025-12-01"), 2))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("condition period");
    // condition periods ending before the lease unit
    assertThatThrownBy(() ->
            run(
                units,
                List.of(leaseUnit(1, 1, "1", YEAR_2025)),
                List.of(condition(1, range("2025-01-01", "2025-11-30"), 1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("condition period");
    // the same rental unit twice
    assertThatThrownBy(
            () -> run(List.of(apartment(1, "50"), apartment(1, "60")), List.of(), List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("listed twice");
    // a lease using the unit outside its availability
    EngineUnit fromApril =
        new EngineUnit(1, UnitType.APARTMENT, new BigDecimal("40"), range("2025-04-01", null));
    assertThatThrownBy(() ->
            run(
                List.of(fromApril),
                List.of(leaseUnit(1, 1, "1", YEAR_2025)),
                List.of(condition(1, YEAR_2025, 1))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("outside its availability");
  }

  @Test
  @DisplayName("Engine input records validate their values")
  void recordValidation() {
    assertThatThrownBy(() -> leaseUnit(1, 1, "0", YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> leaseUnit(1, 1, "1.01", YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> apartment(1, "-1")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> condition(1, YEAR_2025, -1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            SettlementInput.occupancy(
                1, DateRange.from(d("2025-01-01")), List.of(), List.of(), List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new UsageSegment(1, null, null, BigDecimal.ONE, 0, DateRange.from(d("2025-01-01"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UsageSegment(1, null, null, BigDecimal.ZERO, 0, YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UsageSegment(1, 5L, null, BigDecimal.ONE, 0, YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UsageSegment(1, null, null, BigDecimal.ONE, 2, YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new UsageSegment(1, 5L, 6L, BigDecimal.ONE, -1, YEAR_2025))
        .isInstanceOf(IllegalArgumentException.class);
    SettlementInput input =
        new SettlementInput(1, YEAR_2025, null, null, null, null, null, null, null, null, null);
    assertThat(input.units()).isEmpty();
    assertThat(input.prepayments()).isEmpty();
    assertThat(new LeasePrepayments(1, List.of()).prepayments()).isEmpty();
  }
}
