package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.DateRange;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class KeyUnitsTest {

  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);
  private static final long MIETER4 = 4;
  private final SettlementEngine engine = new SettlementEngine();

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  private static DateRange range(String from, String to) {
    return to == null ? DateRange.from(d(from)) : DateRange.of(d(from), d(to));
  }

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
  }

  private static long leaseUnitId(long leaseId, long unitId) {
    return leaseId * 100 + unitId;
  }

  private static EngineLeaseUnit leaseUnit(long leaseId, long unitId, String share, DateRange r) {
    return new EngineLeaseUnit(leaseUnitId(leaseId, unitId), leaseId, unitId, bd(share), r);
  }

  /**
   * Degree-day table 2025 as far as the spec determines it: Jan–Mar from T-05 (170/150/130); Apr =
   * 80 because Mieter4 Jan–Apr = 41,870 / 79 m² = 530 (T-04); May + Sep = 70 because 15.04.–30.09.
   * = 152.67; Jun + Jul = 27 and Aug = 13 because Mietgemeinschaft13 (Jan–Jul) and Mieter15
   * (Aug–Dec) give 31,641 and 21,359 for a 53 m² unit; Oct–Dec = 360. The split May 40 / Sep 30 and
   * Jun 14 / Jul 13 is an assumption that no T-04 value depends on. The real table comes with the
   * reference data (#96).
   */
  private static DegreeDayTable table(int validFrom) {
    return new DegreeDayTable(
        validFrom,
        List.of("170", "150", "130", "80", "40", "14", "13", "13", "30", "80", "120", "160")
            .stream()
            .map(BigDecimal::new)
            .toList());
  }

  /** Flat table: 1000 / 12 is not exact, so 10 × 80 + 2 × 100. */
  private static DegreeDayTable flatTable(int validFrom) {
    List<BigDecimal> values = new ArrayList<>(Collections.nCopies(12, bd("80")));
    values.set(0, bd("100"));
    values.set(1, bd("100"));
    return new DegreeDayTable(validFrom, values);
  }

  private static ConsumptionReadingSummary reading(long rentalUnitId, Long leaseUnitId, String v) {
    return new ConsumptionReadingSummary(1, 1, 2025, "WVZ", rentalUnitId, leaseUnitId, bd(v));
  }

  /**
   * Mieter4 in a 79 m² apartment (unit 2): 2 persons until 30.04., 1 person from 01.05. (T-03). A
   * 50 m² apartment (unit 3) is vacant all year. Lease 9 rents half a garage (unit 5).
   */
  private SettlementInput input(
      List<DegreeDayTable> tables, List<ConsumptionReadingSummary> readings) {
    return new SettlementInput(
        1,
        YEAR_2025,
        List.of(
            EngineUnit.of(2, UnitType.APARTMENT, bd("79")),
            EngineUnit.of(3, UnitType.APARTMENT, bd("50")),
            EngineUnit.of(5, UnitType.GARAGE, bd("18"))),
        List.of(
            leaseUnit(MIETER4, 2, "1", range("2018-03-01", null)),
            leaseUnit(9, 5, "0.5", range("2024-01-01", null))),
        List.of(
            new EngineConditionPeriod(MIETER4, range("2018-03-01", "2025-04-30"), 2),
            new EngineConditionPeriod(MIETER4, range("2025-05-01", null), 1),
            new EngineConditionPeriod(9, range("2024-01-01", null), 1)),
        List.of(),
        null,
        null,
        readings,
        tables,
        List.of());
  }

  private SettlementResult run() {
    return engine.calculate(input(List.of(table(2020)), List.of()));
  }

  @Test
  @DisplayName("T-03: MSE Mieter4, ROUNDUP(79/15) = 6: (6 + 2) × 120 + (6 + 1) × 245 = 2,675")
  void mseT03() {
    SettlementResult result = run();
    assertThat(result.unitsOf(MIETER4, AllocationMethod.MSE)).isEqualByComparingTo("2675");
    assertThat(result.keyUnits())
        .filteredOn(k -> MIETER4 == (k.segment().leaseId() == null ? 0 : k.segment().leaseId()))
        .extracting(k -> k.unitsOf(AllocationMethod.MSE, null))
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(bd("960"), bd("1715"));
  }

  @Test
  @DisplayName("R-03: NHN = area × share × days, PNZ = persons × days, AWE only for apartments")
  void nhnPnzAwe() {
    SettlementResult result = run();
    // 79 m² × 365 days = 28,835 (the NHN units of Mieter4 in T-11)
    assertThat(result.unitsOf(MIETER4, AllocationMethod.NHN)).isEqualByComparingTo("28835");
    assertThat(result.unitsOf(MIETER4, AllocationMethod.PNZ)).isEqualByComparingTo("485");
    assertThat(result.unitsOf(MIETER4, AllocationMethod.AWE)).isEqualByComparingTo("365");
    // half garage: f = 18 × 0.5 = 9 m²; MSE ROUNDUP(9 / 15) = 1, persons only count on apartments
    // (decision 2026-12-04-settlement-persons-only-on-apartments) → 1 × 365; not an apartment → AWE
    // 0
    assertThat(result.unitsOf(9, AllocationMethod.NHN)).isEqualByComparingTo("3285");
    assertThat(result.unitsOf(9, AllocationMethod.MSE)).isEqualByComparingTo("365");
    assertThat(result.unitsOf(9, AllocationMethod.PNZ)).isEqualByComparingTo("0");
    assertThat(result.unitsOf(9, AllocationMethod.AWE)).isEqualByComparingTo("0");
    assertThat(result.unitsOf(99, AllocationMethod.NHN)).isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("R-02/R-03: vacancy has units with 0 persons; free garage half counts too")
  void vacancyUnits() {
    SettlementResult result = run();
    // unit 3: 50 m² × 365 = 18,250; MSE ROUNDUP(50/15) = 4 × 365 = 1,460; AWE 365
    // garage half: 9 m² × 365 = 3,285; MSE 1 × 365 = 365; AWE 0
    assertThat(result.vacancyUnits(AllocationMethod.NHN)).isEqualByComparingTo("21535");
    assertThat(result.vacancyUnits(AllocationMethod.MSE)).isEqualByComparingTo("1825");
    assertThat(result.vacancyUnits(AllocationMethod.PNZ)).isEqualByComparingTo("0");
    assertThat(result.vacancyUnits(AllocationMethod.AWE)).isEqualByComparingTo("365");
  }

  @Test
  @DisplayName(
      "R-03/T-02: persons count for MSE and PNZ only on the apartment, not on the lease's parking"
          + " space or garage")
  void personsOnlyOnApartments() {
    long lease = 7;
    SettlementResult result =
        engine.calculate(
            SettlementInput.occupancy(
                1,
                YEAR_2025,
                List.of(
                    EngineUnit.of(1, UnitType.APARTMENT, bd("79")),
                    EngineUnit.of(2, UnitType.PARKING_SPACE, BigDecimal.ZERO),
                    EngineUnit.of(3, UnitType.GARAGE, bd("18"))),
                List.of(
                    leaseUnit(lease, 1, "1", YEAR_2025),
                    leaseUnit(lease, 2, "1", YEAR_2025),
                    leaseUnit(lease, 3, "1", YEAR_2025)),
                List.of(new EngineConditionPeriod(lease, YEAR_2025, 2))));

    // apartment (6 + 2) × 365 = 2,920; parking space 0; garage ROUNDUP(18/15) = 2 → 2 × 365 = 730
    assertThat(result.unitsOf(lease, AllocationMethod.MSE)).isEqualByComparingTo("3650");
    assertThat(result.unitsOf(lease, AllocationMethod.PNZ)).isEqualByComparingTo("730");
    assertThat(result.unitsOf(lease, AllocationMethod.NHN))
        .isEqualByComparingTo(String.valueOf((79 + 18) * 365));
  }

  @Test
  @DisplayName("R-05: total units G_k = parties + vacancy for every key")
  void totalUnits() {
    SettlementResult result = run();
    for (AllocationMethod method :
        List.of(
            AllocationMethod.NHN,
            AllocationMethod.MSE,
            AllocationMethod.PNZ,
            AllocationMethod.AWE,
            AllocationMethod.AGT,
            AllocationMethod.WVZ)) {
      assertThat(result.totalUnits(method, "WVZ"))
          .as(method.name())
          .isEqualByComparingTo(
              result
                  .unitsOf(MIETER4, method, "WVZ")
                  .add(result.unitsOf(9, method, "WVZ"))
                  .add(result.vacancyUnits(method, "WVZ")));
    }
    assertThat(result.totalUnits(AllocationMethod.NHN)).isEqualByComparingTo("53655");
  }

  @Test
  @DisplayName("R-03/R-04/T-04: AGT = area × degree days; a full year has 1,000 degree days")
  void agt() {
    SettlementResult result = run();
    assertThat(result.unitsOf(MIETER4, AllocationMethod.AGT)).isEqualByComparingTo("79000");
    KeyUnitCalculator calculator = new KeyUnitCalculator(input(List.of(table(2020)), List.of()));
    assertThat(calculator.degreeDays(YEAR_2025)).isEqualByComparingTo("1000");
    // T-05 values within a month
    assertThat(calculator.degreeDays(range("2025-01-01", "2025-01-31")))
        .isEqualByComparingTo("170");
  }

  @Test
  @DisplayName("T-04: 15.04.–30.09. = 152.67; Mieter4 AGT 41,870 + 37,130")
  void agtT04() {
    KeyUnitCalculator calculator = new KeyUnitCalculator(input(List.of(table(2020)), List.of()));
    assertThat(
            calculator
                .degreeDays(range("2025-04-15", "2025-09-30"))
                .setScale(2, java.math.RoundingMode.HALF_UP))
        .isEqualByComparingTo("152.67");
    SettlementResult result = run();
    assertThat(result.keyUnits())
        .filteredOn(k -> Long.valueOf(MIETER4).equals(k.segment().leaseId()))
        .extracting(k -> k.unitsOf(AllocationMethod.AGT, null))
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(bd("41870"), bd("37130"));
  }

  @Test
  @DisplayName("T-04: Mietgemeinschaft13 01.01.–31.07. = 31,641, Mieter15 01.08.–31.12. = 21,359")
  void agtT04TenantChange() {
    // one 53 m² unit, tenant change on 01.08. (area derived from T-04, real data with #96)
    SettlementResult result =
        engine.calculate(
            new SettlementInput(
                1,
                YEAR_2025,
                List.of(EngineUnit.of(7, UnitType.APARTMENT, bd("53"))),
                List.of(
                    leaseUnit(13, 7, "1", range("2020-01-01", "2025-07-31")),
                    leaseUnit(15, 7, "1", range("2025-08-01", null))),
                List.of(
                    new EngineConditionPeriod(13, range("2020-01-01", null), 2),
                    new EngineConditionPeriod(15, range("2025-08-01", null), 1)),
                List.of(),
                null,
                null,
                List.of(),
                List.of(table(2020)),
                List.of()));
    assertThat(result.unitsOf(13, AllocationMethod.AGT)).isEqualByComparingTo("31641");
    assertThat(result.unitsOf(15, AllocationMethod.AGT)).isEqualByComparingTo("21359");
    assertThat(result.totalUnits(AllocationMethod.AGT)).isEqualByComparingTo("53000");
  }

  @Test
  @DisplayName("R-03: MSE rounds up only above a multiple of 15 m² (45 m² → 3, 45.01 m² → 4)")
  void mseExactMultiple() {
    SettlementInput base =
        SettlementInput.occupancy(
            1,
            YEAR_2025,
            List.of(
                EngineUnit.of(1, UnitType.APARTMENT, bd("45")),
                EngineUnit.of(2, UnitType.APARTMENT, bd("45.01"))),
            List.of(),
            List.of());
    SettlementResult result = engine.calculate(base);
    // both vacant all year with 0 persons: 3 × 365 + 4 × 365
    assertThat(result.vacancyUnits(AllocationMethod.MSE)).isEqualByComparingTo("2555");
  }

  @Test
  @DisplayName("R-04: degree days across a year boundary use the table valid in each year")
  void agtAcrossTables() {
    KeyUnitCalculator calculator =
        new KeyUnitCalculator(input(List.of(flatTable(2024), table(2025)), List.of()));
    // December 2024 (flat table: 80) + January 2025 (T-05 table: 170)
    assertThat(calculator.degreeDays(range("2024-12-01", "2025-01-31")))
        .isEqualByComparingTo("250");
    assertThatThrownBy(() -> calculator.degreeDays(range("2023-12-01", "2024-01-31")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("2023");
  }

  @Test
  @DisplayName("R-03: without a degree-day table there are no AGT units; FEST is not defined")
  void agtWithoutTableAndFest() {
    SettlementResult result = engine.calculate(input(List.of(), List.of()));
    assertThatThrownBy(() -> result.totalUnits(AllocationMethod.AGT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("degree-day table");
    assertThatThrownBy(() -> result.totalUnits(AllocationMethod.FEST))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("FEST");
    // a table that starts after the period: the calculation still works, only AGT is unavailable
    SettlementResult tooNew = engine.calculate(input(List.of(table(2026)), List.of()));
    assertThat(tooNew.totalUnits(AllocationMethod.NHN)).isEqualByComparingTo("53655");
    assertThatThrownBy(() -> tooNew.totalUnits(AllocationMethod.AGT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("degree-day table");
  }

  @Test
  @DisplayName(
      "R-03: WVZ = recorded value, once per lease unit even with two segments; vacancy too")
  void wvz() {
    SettlementResult result =
        engine.calculate(
            input(
                List.of(table(2020)),
                List.of(
                    reading(2, leaseUnitId(MIETER4, 2), "6074.854"),
                    reading(3, null, "120.5"),
                    reading(5, leaseUnitId(9, 5), "0"))));
    // Mieter4 has two segments (condition change on 01.05.), the value counts once
    assertThat(result.unitsOf(MIETER4, AllocationMethod.WVZ, "WVZ"))
        .isEqualByComparingTo("6074.854");
    assertThat(result.vacancyUnits(AllocationMethod.WVZ, "WVZ")).isEqualByComparingTo("120.5");
    assertThat(result.totalUnits(AllocationMethod.WVZ, "WVZ")).isEqualByComparingTo("6195.354");
    assertThatThrownBy(() -> result.totalUnits(AllocationMethod.WVZ))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("key code");
  }

  @Test
  @DisplayName("R-03/R-05: two WVZ keys (heat and water meters) keep separate total units")
  void wvzPerKey() {
    SettlementResult result =
        engine.calculate(
            input(
                List.of(table(2020)),
                List.of(
                    reading(2, leaseUnitId(MIETER4, 2), "100"),
                    new ConsumptionReadingSummary(
                        2, 1, 2025, "WASSER", 2, leaseUnitId(MIETER4, 2), bd("30")),
                    new ConsumptionReadingSummary(2, 1, 2025, "WASSER", 3, null, bd("5")))));
    assertThat(result.totalUnits(AllocationMethod.WVZ, "WVZ")).isEqualByComparingTo("100");
    assertThat(result.totalUnits(AllocationMethod.WVZ, "WASSER")).isEqualByComparingTo("35");
    assertThat(result.unitsOf(MIETER4, AllocationMethod.WVZ, "WASSER")).isEqualByComparingTo("30");
    assertThat(result.totalUnits(AllocationMethod.WVZ, "OTHER")).isEqualByComparingTo("0");
    // a 0 value without usage is harmless and ignored
    assertThat(
            engine
                .calculate(input(List.of(table(2020)), List.of(reading(2, 777L, "0"))))
                .totalUnits(AllocationMethod.WVZ, "WVZ"))
        .isEqualByComparingTo("0");
  }

  @Test
  @DisplayName("R-03: a WVZ value without matching usage or vacancy is rejected, not dropped")
  void wvzWithoutSegment() {
    assertThatThrownBy(
            () -> engine.calculate(input(List.of(table(2020)), List.of(reading(2, 777L, "10")))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("lease unit 777");
    // unit 2 is rented all year, so it has no vacancy
    assertThatThrownBy(
            () -> engine.calculate(input(List.of(table(2020)), List.of(reading(2, null, "10")))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("never vacant");
  }

  @Test
  @DisplayName("Key units must belong to the segments of the result")
  void resultConsistency() {
    SettlementResult result = run();
    assertThatThrownBy(
            () -> new SettlementResult(result.periodDays(), result.segments(), List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    SegmentKeyUnits first = result.keyUnits().getFirst();
    assertThat(first.unitsOf(AllocationMethod.FEST, null)).isEqualByComparingTo("0");
    assertThatThrownBy(() ->
            new SegmentKeyUnits(
                first.segment(),
                java.util.Map.of(AllocationMethod.WVZ, BigDecimal.ONE),
                java.util.Map.of()))
        .isInstanceOf(IllegalArgumentException.class);
    SettlementResult empty =
        engine.calculate(SettlementInput.occupancy(1, YEAR_2025, List.of(), List.of(), List.of()));
    assertThat(empty.totalUnits(AllocationMethod.AGT)).isEqualByComparingTo("0");
  }
}
