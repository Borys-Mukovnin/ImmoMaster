package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Shares per cost line, heating and CO2 allocation and control totals (R-06, R-07, R-09, R-13). */
class CostAllocationTest {

  private static final DateRange YEAR_2025 = DateRange.ofYear(2025);
  private static final long MIETER4 = 4;
  private static final long GARAGE_LEASE = 9;
  private static final long MIETER4_UNIT = 402;
  private static final Money TOLERANCE = Money.of("0.001");

  private final SettlementEngine engine = new SettlementEngine();

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
  }

  private static CostItemSummary item(
      long id, String name, AllocationMethod method, String keyCode, String amount) {
    return item(id, name, method, keyCode, amount, "1", false, true);
  }

  private static CostItemSummary item(
      long id,
      String name,
      AllocationMethod method,
      String keyCode,
      String amount,
      String factor,
      boolean heating,
      boolean allocatable) {
    return new CostItemSummary(
        id,
        1,
        2025,
        10 + id,
        name,
        null,
        allocatable,
        heating,
        name,
        null,
        null,
        null,
        keyCode,
        keyCode,
        method,
        bd(factor),
        1,
        Money.of(amount));
  }

  private static DegreeDayTable flatTable() {
    List<BigDecimal> values = new ArrayList<>(Collections.nCopies(12, bd("80")));
    values.set(0, bd("100"));
    values.set(1, bd("100"));
    return new DegreeDayTable(2020, values);
  }

  private static ConsumptionReadingSummary reading(
      String keyCode, long rentalUnitId, Long leaseUnitId, String value) {
    return new ConsumptionReadingSummary(1, 1, 2025, keyCode, rentalUnitId, leaseUnitId, bd(value));
  }

  /**
   * Mieter4 in a 79 m² apartment (unit 2) all year, 2 persons until 30.04., then 1 (as T-03). A 50
   * m² apartment (unit 3) is vacant all year. Lease 9 rents half of an 18 m² garage (unit 5).
   */
  private static SettlementInput input(
      List<CostItemSummary> items,
      HeatingCostSplit heating,
      Co2CostSplit co2,
      List<ConsumptionReadingSummary> readings,
      List<DegreeDayTable> tables) {
    return new SettlementInput(
        1,
        YEAR_2025,
        List.of(
            EngineUnit.of(2, UnitType.APARTMENT, bd("79")),
            EngineUnit.of(3, UnitType.APARTMENT, bd("50")),
            EngineUnit.of(5, UnitType.GARAGE, bd("18"))),
        List.of(
            new EngineLeaseUnit(
                MIETER4_UNIT, MIETER4, 2, BigDecimal.ONE, DateRange.from(d("2018-03-01"))),
            new EngineLeaseUnit(905, GARAGE_LEASE, 5, bd("0.5"), DateRange.from(d("2024-01-01")))),
        List.of(
            new EngineConditionPeriod(MIETER4, DateRange.of(d("2018-03-01"), d("2025-04-30")), 2),
            new EngineConditionPeriod(MIETER4, DateRange.from(d("2025-05-01")), 1),
            new EngineConditionPeriod(GARAGE_LEASE, DateRange.from(d("2024-01-01")), 1)),
        items,
        heating,
        co2,
        readings,
        tables,
        List.of());
  }

  private CostAllocation allocate(SettlementInput input) {
    return engine.allocateCosts(input, engine.calculate(input));
  }

  private static CostShareLine line(CostAllocation allocation, CostShareKind kind) {
    return allocation.lines().stream().filter(l -> l.kind() == kind).findFirst().orElseThrow();
  }

  private static List<ConsumptionReadingSummary> heatReadings() {
    return List.of(reading("WVZ", 2, MIETER4_UNIT, "6074.854"), reading("WVZ", 3, null, "925.146"));
  }

  private static HeatingCostSplit heatingSplit(String ancillary) {
    return HeatingCostSplit.of(
        1, 2025, Money.of("3000.00"), Money.of(ancillary), bd("70"), AllocationMethod.NHN);
  }

  @Test
  @DisplayName("R-06: share = amount × E / G_k with amount = Σ invoices × factor")
  void shareFormula() {
    SettlementInput input =
        input(
            List.of(
                item(1, "Grundsteuer", AllocationMethod.NHN, "NHN", "1000.00", "0.5", false, true)),
            null,
            null,
            List.of(),
            List.of());
    SettlementResult result = engine.calculate(input);
    CostAllocation allocation = engine.allocateCosts(input, result);

    CostShareLine line = line(allocation, CostShareKind.COST_ITEM);
    assertThat(line.costItemId()).isEqualTo(1);
    assertThat(line.amount()).isEqualTo(Money.of("500.00"));
    BigDecimal g = result.totalUnits(AllocationMethod.NHN);
    assertThat(line.totalUnits()).isEqualByComparingTo(g);
    // Mieter4: 79 m² × 365 days; garage lease: 18 m² × 0.5 × 365; vacancy: 50 m² + 9 m² × 365
    assertThat(g).isEqualByComparingTo(bd("79").add(bd("9")).add(bd("59")).multiply(bd("365")));
    assertThat(line.shareOf(MIETER4)).isEqualTo(Money.of("500").times(bd("28835")).dividedBy(g));
    assertThat(line.shareOf(MIETER4).amount()).isEqualByComparingTo("268.7074829932");
    assertThat(line.shareOf(GARAGE_LEASE).amount()).isEqualByComparingTo("30.6122448980");
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("T-11: Mieter4 MSE 2,675, WVZ 6,074.854 and NHN 28,835 units feed the share formula")
  void t11Units() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(1, "VK-1", AllocationMethod.MSE, "MSE", "300.00"),
                    item(2, "VK-6", AllocationMethod.WVZ, "WVZ", "700.00"),
                    item(3, "GA-1", AllocationMethod.NHN, "NHN", "400.00")),
                null,
                null,
                heatReadings(),
                List.of()));
    assertThat(allocation.lines())
        .extracting(l ->
            l.partyShares().stream()
                .filter(s -> s.leaseId() == MIETER4)
                .findFirst()
                .orElseThrow()
                .units())
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(bd("2675"), bd("6074.854"), bd("28835"));
    for (CostShareLine line : allocation.lines()) {
      BigDecimal e =
          line.partyShares().stream()
              .filter(s -> s.leaseId() == MIETER4)
              .findFirst()
              .orElseThrow()
              .units();
      assertThat(line.shareOf(MIETER4))
          .isEqualTo(line.amount().times(e).dividedBy(line.totalUnits()));
    }
    // WVZ: 6,074.854 of 7,000 units
    assertThat(line(allocation, CostShareKind.COST_ITEM).keyCode()).isEqualTo("MSE");
    assertThat(allocation.lines().get(1).shareOf(MIETER4)).isEqualTo(Money.of("607.4854"));
  }

  @Test
  @DisplayName("R-06: the vacancy gets the landlord's part of every line")
  void vacancyShare() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(item(1, "Müllabfuhr", AllocationMethod.NHN, "NHN", "147.00")),
                null,
                null,
                List.of(),
                List.of()));
    CostShareLine line = line(allocation, CostShareKind.COST_ITEM);
    // 50 m² apartment + free half of the garage (9 m²) of 147 m²
    assertThat(line.vacancyUnits()).isEqualByComparingTo(bd("59").multiply(bd("365")));
    assertThat(line.vacancyShare()).isEqualTo(Money.of("59.00"));
    assertThat(allocation.vacancyShare()).isEqualTo(Money.of("59.00"));
    assertThat(allocation.costShareOf(MIETER4)).isEqualTo(Money.of("79.00"));
    assertThat(allocation.costShareOf(GARAGE_LEASE)).isEqualTo(Money.of("9.00"));
  }

  @Test
  @DisplayName(
      "R-07: heating items are not allocated on their own; base by NHN, consumption by WVZ")
  void heating() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(
                        1,
                        "Wartung Heizung",
                        AllocationMethod.NHN,
                        "NHN",
                        "300.00",
                        "1",
                        true,
                        true),
                    item(
                        2,
                        "Strom Heizung",
                        AllocationMethod.NHN,
                        "NHN",
                        "200.00",
                        "1",
                        true,
                        true)),
                heatingSplit("500.00"),
                null,
                heatReadings(),
                List.of()));
    assertThat(allocation.lines())
        .extracting(CostShareLine::kind)
        .containsExactly(CostShareKind.HEATING_BASE, CostShareKind.HEATING_CONSUMPTION);
    // H = 3,500; v = 70 %: consumption 2,450, base 1,050
    CostShareLine base = line(allocation, CostShareKind.HEATING_BASE);
    assertThat(base.amount()).isEqualTo(Money.of("1050.00"));
    assertThat(base.method()).isEqualTo(AllocationMethod.NHN);
    assertThat(base.shareOf(MIETER4))
        .isEqualTo(Money.of("1050").times(bd("79")).dividedBy(bd("147")));
    CostShareLine consumption = line(allocation, CostShareKind.HEATING_CONSUMPTION);
    assertThat(consumption.amount()).isEqualTo(Money.of("2450.00"));
    assertThat(consumption.keyCode()).isEqualTo("WVZ");
    assertThat(consumption.totalUnits()).isEqualByComparingTo("7000");
    assertThat(consumption.shareOf(MIETER4)).isEqualTo(Money.of("2126.1989"));
    assertThat(consumption.shareOf(GARAGE_LEASE)).isEqualTo(Money.ZERO);
    assertThat(consumption.vacancyShare()).isEqualTo(Money.of("323.8011"));
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("R-07: the heating base costs can also be allocated by degree days (AGT)")
  void heatingBaseByAgt() {
    HeatingCostSplit split =
        HeatingCostSplit.of(
            1, 2025, Money.of("1000.00"), Money.ZERO, bd("50"), AllocationMethod.AGT);
    CostAllocation allocation =
        allocate(input(List.of(), split, null, heatReadings(), List.of(flatTable())));
    CostShareLine base = line(allocation, CostShareKind.HEATING_BASE);
    assertThat(base.method()).isEqualTo(AllocationMethod.AGT);
    assertThat(base.amount()).isEqualTo(Money.of("500.00"));
    assertThat(base.controlTotalsMatch()).isTrue();
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("R-09: CO2 tenant share split with v and the heating keys; landlord share separate")
  void co2() {
    Co2CostSplit co2 =
        Co2CostSplit.of(1, 2025, Money.of("400.00"), bd("3000"), bd("21.7"), bd("30"));
    CostAllocation allocation =
        allocate(input(List.of(), heatingSplit("0.00"), co2, heatReadings(), List.of()));
    assertThat(allocation.co2LandlordShare()).isEqualTo(Money.of("120.00"));
    // tenant share 280: 70 % = 196 by WVZ, 84 by NHN
    CostShareLine base = line(allocation, CostShareKind.CO2_BASE);
    CostShareLine consumption = line(allocation, CostShareKind.CO2_CONSUMPTION);
    assertThat(base.amount()).isEqualTo(Money.of("84.00"));
    assertThat(base.method()).isEqualTo(AllocationMethod.NHN);
    assertThat(consumption.amount()).isEqualTo(Money.of("196.00"));
    assertThat(consumption.keyCode()).isEqualTo("WVZ");
    assertThat(consumption.shareOf(MIETER4)).isEqualTo(Money.of("170.095912"));
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("R-09: pellets have no CO2 price; the CO2 lines are 0 €")
  void co2Pellets() {
    Co2CostSplit co2 = Co2CostSplit.of(1, 2025, Money.ZERO, bd("0"), bd("0"), bd("0"));
    CostAllocation allocation =
        allocate(input(List.of(), heatingSplit("0.00"), co2, heatReadings(), List.of()));
    assertThat(allocation.co2LandlordShare()).isEqualTo(Money.ZERO);
    assertThat(line(allocation, CostShareKind.CO2_BASE).shareOf(MIETER4)).isEqualTo(Money.ZERO);
    assertThat(line(allocation, CostShareKind.CO2_CONSUMPTION).sharesTotal()).isEqualTo(Money.ZERO);
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("R-06: G_k = 0 with amount > 0 blocks the pre-check; with 0 € it does not")
  void noTotalUnits() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(1, "Kaltwasser", AllocationMethod.WVZ, "KW", "250.00"),
                    item(2, "Leer", AllocationMethod.WVZ, "KW", "0.00")),
                null,
                null,
                List.of(),
                List.of()));
    assertThat(allocation.releaseAllowed()).isFalse();
    assertThat(allocation.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.type()).isEqualTo(AllocationProblem.Type.NO_TOTAL_UNITS);
          assertThat(p.costItemId()).isEqualTo(1);
          assertThat(p.keyCode()).isEqualTo("KW");
          assertThat(p.message()).contains("Kaltwasser").contains("G = 0");
        });
    assertThat(allocation.lines())
        .singleElement()
        .extracting(CostShareLine::costItemId)
        .isEqualTo(2L);
  }

  @Test
  @DisplayName("R-06: FEST and AGT without degree-day table cannot be allocated (pre-check fails)")
  void keyNotAvailable() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(1, "Kabel", AllocationMethod.FEST, "FEST", "100.00"),
                    item(2, "Heizung AGT", AllocationMethod.AGT, "AGT", "100.00")),
                null,
                null,
                List.of(),
                List.of()));
    assertThat(allocation.lines()).isEmpty();
    assertThat(allocation.problems())
        .extracting(AllocationProblem::type, AllocationProblem::costItemId)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(AllocationProblem.Type.KEY_NOT_AVAILABLE, 1L),
            org.assertj.core.groups.Tuple.tuple(AllocationProblem.Type.KEY_NOT_AVAILABLE, 2L));
    assertThat(allocation.problems().get(0).message()).contains("FEST");
    assertThat(allocation.problems().get(1).message()).contains("Gradtagstabelle");
  }

  @Test
  @DisplayName("R-07/R-09: heating items or CO2 tenant share without heating split block release")
  void missingHeatingSplit() {
    Co2CostSplit co2 = Co2CostSplit.of(1, 2025, Money.of("100.00"), bd("1000"), bd("10"), bd("0"));
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(
                        1,
                        "Wartung Heizung",
                        AllocationMethod.NHN,
                        "NHN",
                        "300.00",
                        "1",
                        true,
                        true)),
                null,
                co2,
                List.of(),
                List.of()));
    assertThat(allocation.lines()).isEmpty();
    assertThat(allocation.problems())
        .extracting(AllocationProblem::type)
        .containsExactly(
            AllocationProblem.Type.MISSING_HEATING_SPLIT,
            AllocationProblem.Type.MISSING_HEATING_SPLIT);
  }

  @Test
  @DisplayName("R-07: heating items that do not match the split's ancillary costs block release")
  void heatingItemsMismatch() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(
                        1,
                        "Wartung Heizung",
                        AllocationMethod.NHN,
                        "NHN",
                        "300.00",
                        "1",
                        true,
                        true)),
                heatingSplit("200.00"),
                null,
                heatReadings(),
                List.of()));
    assertThat(allocation.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.type()).isEqualTo(AllocationProblem.Type.CONTROL_TOTAL);
          assertThat(p.message()).contains("200,00 €").contains("300,00 €");
        });
  }

  @Test
  @DisplayName("R-07: non-allocatable heating items are borne by the landlord, not in the check")
  void nonAllocatableHeatingItem() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(
                        1,
                        "Wartung Heizung",
                        AllocationMethod.NHN,
                        "NHN",
                        "200.00",
                        "1",
                        true,
                        true),
                    item(
                        2,
                        "Tankreinigung",
                        AllocationMethod.NHN,
                        "NHN",
                        "80.00",
                        "1",
                        true,
                        false)),
                heatingSplit("200.00"),
                null,
                heatReadings(),
                List.of()));
    assertThat(allocation.problems()).isEmpty();
    assertThat(allocation.lines()).noneMatch(l -> Long.valueOf(2).equals(l.costItemId()));
  }

  @Test
  @DisplayName("R-07: heating consumption without heat meter readings (G = 0) blocks release")
  void heatingWithoutReadings() {
    CostAllocation allocation =
        allocate(input(List.of(), heatingSplit("0.00"), null, List.of(), List.of()));
    assertThat(allocation.problems())
        .singleElement()
        .satisfies(p -> {
          assertThat(p.type()).isEqualTo(AllocationProblem.Type.NO_TOTAL_UNITS);
          assertThat(p.keyCode()).isEqualTo("WVZ");
          assertThat(p.message()).contains("Heizkosten Verbrauchskosten");
        });
    assertThat(allocation.lines())
        .extracting(CostShareLine::kind)
        .containsExactly(CostShareKind.HEATING_BASE);
  }

  @Test
  @DisplayName("R-07/R-09: heating and CO2 base by AGT without degree-day table block release")
  void heatingAgtWithoutTable() {
    HeatingCostSplit split =
        HeatingCostSplit.of(
            1, 2025, Money.of("1000.00"), Money.ZERO, bd("50"), AllocationMethod.AGT);
    Co2CostSplit co2 = Co2CostSplit.of(1, 2025, Money.of("100.00"), bd("1"), bd("10"), bd("0"));
    CostAllocation allocation = allocate(input(List.of(), split, co2, heatReadings(), List.of()));
    assertThat(allocation.problems())
        .extracting(AllocationProblem::type)
        .containsExactly(
            AllocationProblem.Type.KEY_NOT_AVAILABLE, AllocationProblem.Type.KEY_NOT_AVAILABLE);
    assertThat(allocation.lines())
        .extracting(CostShareLine::kind)
        .containsExactly(CostShareKind.HEATING_CONSUMPTION, CostShareKind.CO2_CONSUMPTION);
  }

  @Test
  @DisplayName("R-09: the CO2 base part uses AGT when the heating base costs do")
  void co2BaseByAgt() {
    HeatingCostSplit split =
        HeatingCostSplit.of(
            1, 2025, Money.of("1000.00"), Money.ZERO, bd("60"), AllocationMethod.AGT);
    Co2CostSplit co2 = Co2CostSplit.of(1, 2025, Money.of("100.00"), bd("1"), bd("10"), bd("0"));
    CostAllocation allocation =
        allocate(input(List.of(), split, co2, heatReadings(), List.of(flatTable())));
    CostShareLine base = line(allocation, CostShareKind.CO2_BASE);
    assertThat(base.method()).isEqualTo(AllocationMethod.AGT);
    assertThat(base.amount()).isEqualTo(Money.of("40.00"));
    assertThat(line(allocation, CostShareKind.CO2_CONSUMPTION).amount())
        .isEqualTo(Money.of("60.00"));
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName("R-07/R-09: heating or CO2 splits of another property are not allocated")
  void splitOfOtherProperty() {
    HeatingCostSplit heating =
        HeatingCostSplit.of(
            2, 2025, Money.of("1000.00"), Money.ZERO, bd("50"), AllocationMethod.NHN);
    Co2CostSplit co2 = Co2CostSplit.of(2, 2025, Money.of("100.00"), bd("1"), bd("10"), bd("0"));
    CostAllocation allocation = allocate(input(List.of(), heating, co2, heatReadings(), List.of()));
    assertThat(allocation.lines()).isEmpty();
    assertThat(allocation.problems())
        .hasSize(2)
        .allSatisfy(p -> assertThat(p.message()).contains("anderen Liegenschaft"));
  }

  @Test
  @DisplayName("R-06: cost types that may not be passed on to tenants are not allocated")
  void notAllocatable() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(
                        1, "Verwaltung", AllocationMethod.NHN, "NHN", "500.00", "1", false, false)),
                null,
                null,
                List.of(),
                List.of()));
    assertThat(allocation.lines()).isEmpty();
    assertThat(allocation.releaseAllowed()).isTrue();
  }

  @Test
  @DisplayName(
      "R-13/T-12: per key Σ units = G_k, per line |Σ shares incl. vacancy − amount| ≤ 0.001 €")
  void controlTotals() {
    CostAllocation allocation =
        allocate(
            input(
                List.of(
                    item(1, "A", AllocationMethod.NHN, "NHN", "1000.00"),
                    item(2, "B", AllocationMethod.MSE, "MSE", "333.33"),
                    item(3, "C", AllocationMethod.PNZ, "PNZ", "77.77"),
                    item(4, "D", AllocationMethod.AWE, "AWE", "12.34", "0.333333", false, true),
                    item(5, "E", AllocationMethod.WVZ, "WVZ", "999.99")),
                heatingSplit("0.00"),
                Co2CostSplit.of(1, 2025, Money.of("123.45"), bd("1"), bd("40"), bd("60")),
                heatReadings(),
                List.of(flatTable())));
    assertThat(allocation.problems()).isEmpty();
    assertThat(allocation.releaseAllowed()).isTrue();
    assertThat(allocation.lines()).hasSize(9);
    for (CostShareLine line : allocation.lines()) {
      assertThat(line.unitsTotal()).isEqualByComparingTo(line.totalUnits());
      assertThat(line.sharesTotal().minus(line.amount()).abs().isGreaterThan(TOLERANCE)).isFalse();
      assertThat(line.controlTotalsMatch()).isTrue();
    }
  }

  @Test
  @DisplayName("R-13: a line whose shares miss the amount by more than 0.001 € fails the check")
  void controlTotalTolerance() {
    List<PartyCostShare> shares = List.of(new PartyCostShare(MIETER4, bd("1"), Money.of("99.999")));
    CostShareLine ok =
        new CostShareLine(
            CostShareKind.COST_ITEM,
            1L,
            "X",
            AllocationMethod.NHN,
            "NHN",
            Money.of("100"),
            bd("2"),
            shares,
            bd("1"),
            Money.ZERO);
    assertThat(ok.controlTotalsMatch()).isTrue();
    CostShareLine tooFar =
        new CostShareLine(
            CostShareKind.COST_ITEM,
            1L,
            "X",
            AllocationMethod.NHN,
            "NHN",
            Money.of("100.002"),
            bd("2"),
            shares,
            bd("1"),
            Money.ZERO);
    assertThat(tooFar.controlTotalsMatch()).isFalse();
    CostShareLine unitsOff =
        new CostShareLine(
            CostShareKind.COST_ITEM,
            1L,
            "X",
            AllocationMethod.NHN,
            "NHN",
            Money.of("99.999"),
            bd("3"),
            shares,
            bd("1"),
            Money.ZERO);
    assertThat(unitsOff.controlTotalsMatch()).isFalse();
  }

  @Test
  @DisplayName("R-12: shares stay unrounded (10 decimal places)")
  void unrounded() {
    SettlementInput input =
        new SettlementInput(
            1,
            YEAR_2025,
            List.of(
                EngineUnit.of(1, UnitType.APARTMENT, bd("10")),
                EngineUnit.of(2, UnitType.APARTMENT, bd("10")),
                EngineUnit.of(3, UnitType.APARTMENT, bd("10"))),
            List.of(
                new EngineLeaseUnit(101, 1, 1, BigDecimal.ONE, DateRange.from(d("2020-01-01"))),
                new EngineLeaseUnit(202, 2, 2, BigDecimal.ONE, DateRange.from(d("2020-01-01"))),
                new EngineLeaseUnit(303, 3, 3, BigDecimal.ONE, DateRange.from(d("2020-01-01")))),
            List.of(
                new EngineConditionPeriod(1, DateRange.from(d("2020-01-01")), 1),
                new EngineConditionPeriod(2, DateRange.from(d("2020-01-01")), 1),
                new EngineConditionPeriod(3, DateRange.from(d("2020-01-01")), 1)),
            List.of(item(1, "Drittel", AllocationMethod.NHN, "NHN", "100.00")),
            null,
            null,
            List.of(),
            List.of(),
            List.of());
    CostShareLine line = line(allocate(input), CostShareKind.COST_ITEM);
    assertThat(line.shareOf(1).amount()).isEqualByComparingTo("33.3333333333");
    assertThat(line.sharesTotal().amount()).isEqualByComparingTo("99.9999999999");
    assertThat(line.controlTotalsMatch()).isTrue();
  }
}
