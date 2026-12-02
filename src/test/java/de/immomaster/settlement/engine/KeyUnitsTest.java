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

  /** T-05 months (Jan 170, Feb 150, Mar 130); the rest is synthetic and adds up to 1000. */
  private static DegreeDayTable table(int validFrom) {
    return new DegreeDayTable(
        validFrom,
        List.of("170", "150", "130", "70", "70", "70", "60", "60", "60", "60", "50", "50").stream()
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
        .extracting(k -> k.unitsOf(AllocationMethod.MSE))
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
    // half garage: f = 18 × 0.5 = 9 m²; MSE ROUNDUP(9 / 15) = 1; not an apartment → AWE 0
    assertThat(result.unitsOf(9, AllocationMethod.NHN)).isEqualByComparingTo("3285");
    assertThat(result.unitsOf(9, AllocationMethod.MSE)).isEqualByComparingTo("730");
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
      assertThat(result.totalUnits(method))
          .as(method.name())
          .isEqualByComparingTo(
              result
                  .unitsOf(MIETER4, method)
                  .add(result.unitsOf(9, method))
                  .add(result.vacancyUnits(method)));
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
    // a table that starts after the period is an error, not 0
    assertThatThrownBy(() -> engine.calculate(input(List.of(table(2026)), List.of())))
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
    assertThat(result.unitsOf(MIETER4, AllocationMethod.WVZ)).isEqualByComparingTo("6074.854");
    assertThat(result.vacancyUnits(AllocationMethod.WVZ)).isEqualByComparingTo("120.5");
    assertThat(result.totalUnits(AllocationMethod.WVZ)).isEqualByComparingTo("6195.354");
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
    assertThat(first.unitsOf(AllocationMethod.FEST)).isEqualByComparingTo("0");
    SettlementResult empty =
        engine.calculate(SettlementInput.occupancy(1, YEAR_2025, List.of(), List.of(), List.of()));
    assertThat(empty.totalUnits(AllocationMethod.AGT)).isEqualByComparingTo("0");
  }
}
