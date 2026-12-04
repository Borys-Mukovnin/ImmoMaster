package de.immomaster.settlement.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.costs.InMemoryCostService;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.masterdata.UnitType;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Parallel test against the Excel solution (spec 3.8, 7.3): the complete reference data 2025 from
 * {@code src/test/resources/reference-2025/} runs through the settlement engine, with the cost data
 * coming from {@link InMemoryCostService}. All prepayments are paid (IST = SOLL). Deviations
 * allowed by 3.8: ≤ 0.01 € per party, ≤ 0.001 € per control total.
 */
class ReferenceYear2025Test {

  private static final String DIR = "/reference-2025/";
  private static final long PROPERTY = 1;
  private static final int YEAR = 2025;
  private static final String WVZ = "WVZ";
  private static final long EG_R = 2;
  private static final Money PARTY_TOLERANCE = Money.of("0.01");
  private static final BigDecimal CONTROL_TOLERANCE = new BigDecimal("0.001");

  private static final Map<String, Long> LEASES = new LinkedHashMap<>();
  private static final Map<String, CostItemSummary> COST_ITEMS = new LinkedHashMap<>();
  private static HeatingCostSplit heatingSplit;
  private static SettlementCalculation calculation;

  @BeforeAll
  static void settleReferenceYear() {
    for (CSVRecord r : read("leases.csv")) {
      LEASES.put(r.get("party"), Long.valueOf(r.get("lease_id")));
    }
    CostService costs = referenceCosts();
    heatingSplit = costs.heatingCostSplit(PROPERTY, YEAR).orElseThrow();
    DateRange period = DateRange.ofYear(YEAR);
    SettlementInput input =
        new SettlementInput(
            PROPERTY,
            period,
            units(),
            leaseUnits(),
            conditions(),
            costs.costItems(PROPERTY, YEAR),
            heatingSplit,
            costs.co2CostSplit(PROPERTY, YEAR).orElseThrow(),
            costs.consumptionReadings(PROPERTY, YEAR),
            List.of(costs.degreeDayTable(YEAR).orElseThrow()),
            prepayments());
    calculation = new SettlementEngine().settle(input);
  }

  // --- reading the reference data ---

  private static List<CSVRecord> read(String file) {
    InputStream in = ReferenceYear2025Test.class.getResourceAsStream(DIR + file);
    Objects.requireNonNull(in, "missing reference file " + file);
    try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
      return CSVFormat.DEFAULT
          .builder()
          .setHeader()
          .setSkipHeaderRecord(true)
          .get()
          .parse(reader)
          .getRecords();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static BigDecimal decimal(CSVRecord r, String column) {
    return new BigDecimal(r.get(column));
  }

  private static LocalDate dateOrNull(CSVRecord r, String column) {
    String value = r.get(column);
    return value.isBlank() ? null : LocalDate.parse(value);
  }

  private static DateRange range(CSVRecord r, String from, String to) {
    LocalDate end = dateOrNull(r, to);
    LocalDate start = LocalDate.parse(r.get(from));
    return end == null ? DateRange.from(start) : DateRange.of(start, end);
  }

  private static List<EngineUnit> units() {
    return read("units.csv").stream()
        .map(r ->
            EngineUnit.of(
                Long.parseLong(r.get("unit_id")),
                UnitType.valueOf(r.get("unit_type")),
                decimal(r, "living_area")))
        .toList();
  }

  private static List<EngineLeaseUnit> leaseUnits() {
    Map<Long, DateRange> leaseRanges = new LinkedHashMap<>();
    for (CSVRecord r : read("leases.csv")) {
      leaseRanges.put(Long.valueOf(r.get("lease_id")), range(r, "start", "end"));
    }
    return read("lease-units.csv").stream()
        .map(r -> {
          long leaseId = Long.parseLong(r.get("lease_id"));
          return new EngineLeaseUnit(
              Long.parseLong(r.get("lease_unit_id")),
              leaseId,
              Long.parseLong(r.get("unit_id")),
              decimal(r, "share"),
              leaseRanges.get(leaseId));
        })
        .toList();
  }

  private static List<EngineConditionPeriod> conditions() {
    return read("conditions.csv").stream()
        .map(r ->
            new EngineConditionPeriod(
                Long.parseLong(r.get("lease_id")),
                range(r, "valid_from", "valid_to"),
                Integer.parseInt(r.get("household_size"))))
        .toList();
  }

  /** IST = SOLL (7.3): every prepayment type is paid in full. */
  private static List<LeasePrepayments> prepayments() {
    return read("prepayments.csv").stream()
        .map(r ->
            new LeasePrepayments(
                Long.parseLong(r.get("lease_id")),
                List.of(
                    paid(ChargeType.PREPAYMENT_OPERATING, r.get("operating")),
                    paid(ChargeType.PREPAYMENT_HEATING, r.get("heating")),
                    paid(ChargeType.PREPAYMENT_UTILITIES, r.get("utilities")))))
        .toList();
  }

  private static PrepaymentSummary paid(ChargeType type, String amount) {
    return new PrepaymentSummary(type, Money.of(amount), Money.of(amount));
  }

  private static InMemoryCostService referenceCosts() {
    InMemoryCostService costs = new InMemoryCostService();
    long id = 1;
    for (CSVRecord r : read("cost-items.csv")) {
      if (r.get("kind").equals("ITEM")) {
        CostItemSummary item =
            costItem(
                id++,
                r.get("name"),
                r.get("cost_group"),
                r.get("allocation_key"),
                false,
                Money.of(r.get("amount")));
        COST_ITEMS.put(r.get("code"), item);
        costs.withCostItems(item);
      }
    }
    Map<String, String> heating = new LinkedHashMap<>();
    Money ancillary = Money.ZERO;
    for (CSVRecord r : read("heating.csv")) {
      String component = r.get("component");
      if (component.startsWith("ancillary:")) {
        Money amount = Money.of(r.get("amount"));
        ancillary = ancillary.plus(amount);
        costs.withCostItems(
            costItem(
                id++,
                component.substring("ancillary:".length()),
                "Heizkosten",
                "NHN",
                true,
                amount));
      } else {
        heating.put(component, r.get("amount"));
      }
    }
    costs.withHeatingCostSplit(
        HeatingCostSplit.of(
            PROPERTY,
            YEAR,
            Money.of(heating.get("fuel_costs")),
            ancillary,
            new BigDecimal(heating.get("consumption_share_percent")),
            AllocationMethod.valueOf(heating.get("base_cost_key"))));
    // wood pellets: no CO2 costs (VK-7/VK-8 = 0 €, E-07); landlord share 20 % as in the Excel sheet
    costs.withCo2CostSplit(
        Co2CostSplit.of(
            PROPERTY, YEAR, Money.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.valueOf(20)));
    Map<Long, Long> unitOfLeaseUnit = new LinkedHashMap<>();
    for (CSVRecord r : read("lease-units.csv")) {
      unitOfLeaseUnit.put(Long.valueOf(r.get("lease_unit_id")), Long.valueOf(r.get("unit_id")));
    }
    for (CSVRecord r : read("consumption.csv")) {
      long leaseUnitId = Long.parseLong(r.get("lease_unit_id"));
      costs.withConsumptionReadings(
          new ConsumptionReadingSummary(
              leaseUnitId,
              PROPERTY,
              YEAR,
              WVZ,
              unitOfLeaseUnit.get(leaseUnitId),
              leaseUnitId,
              decimal(r, "wvz")));
    }
    costs.withDegreeDayTable(
        new DegreeDayTable(
            YEAR, read("degree-days.csv").stream().map(r -> decimal(r, "per_mille")).toList()));
    return costs;
  }

  private static CostItemSummary costItem(
      long id, String name, String group, String key, boolean heating, Money amount) {
    AllocationMethod method = AllocationMethod.valueOf(key);
    return new CostItemSummary(
        id,
        PROPERTY,
        YEAR,
        100 + id,
        name,
        null,
        true,
        heating,
        name,
        group,
        null,
        null,
        key,
        key,
        method,
        BigDecimal.ONE,
        1,
        amount);
  }

  private static Map<String, String> expectedTotals() {
    Map<String, String> totals = new LinkedHashMap<>();
    read("expected-totals.csv").forEach(r -> totals.put(r.get("name"), r.get("value")));
    return totals;
  }

  private static PartySettlementResult party(String name) {
    return calculation.party(LEASES.get(name)).orElseThrow();
  }

  // --- tests ---

  @Test
  @DisplayName("7.3: the reference data has the 19 positions, 7 parties and 387 m² of the Excel")
  void referenceDataIsComplete() {
    assertThat(read("cost-items.csv")).hasSize(19);
    assertThat(LEASES).hasSize(7);
    assertThat(
            units().stream()
                .filter(u -> u.unitType() == UnitType.APARTMENT)
                .map(EngineUnit::livingArea)
                .reduce(BigDecimal.ZERO, BigDecimal::add))
        .isEqualByComparingTo("387");
    // 6 apartments, 6 parking spaces, 2 garages, 1 storage room
    assertThat(units()).hasSize(15);
  }

  @Test
  @DisplayName("T-02: total units 2025 per key NHN, MSE, AGT, WVZ and PNZ")
  void totalUnitsPerKey() {
    Map<String, String> expected = expectedTotals();
    SettlementResult result = calculation.result();

    assertThat(result.totalUnits(AllocationMethod.NHN))
        .isEqualByComparingTo(expected.get("units:NHN"));
    assertThat(result.totalUnits(AllocationMethod.MSE))
        .isEqualByComparingTo(expected.get("units:MSE"));
    assertThat(result.totalUnits(AllocationMethod.AGT))
        .isCloseTo(new BigDecimal(expected.get("units:AGT")), within(CONTROL_TOLERANCE));
    assertThat(result.totalUnits(AllocationMethod.WVZ, WVZ))
        .isEqualByComparingTo(expected.get("units:WVZ"));
    assertThat(result.totalUnits(AllocationMethod.PNZ))
        .isEqualByComparingTo(expected.get("units:PNZ"));
  }

  @Test
  @DisplayName(
      "T-04: AGT per party: Mieter15 21,359; Mietgemeinschaft13 31,641; Mieter4 41,870 + 37,130")
  void degreeDayUnitsPerParty() {
    SettlementResult result = calculation.result();

    assertThat(result.unitsOf(LEASES.get("Mieter15"), AllocationMethod.AGT))
        .isCloseTo(new BigDecimal("21359"), within(CONTROL_TOLERANCE));
    assertThat(result.unitsOf(LEASES.get("Mietgemeinschaft13"), AllocationMethod.AGT))
        .isCloseTo(new BigDecimal("31641"), within(CONTROL_TOLERANCE));
    assertThat(mieter4ApartmentAgt(LocalDate.of(2025, 1, 1)))
        .isCloseTo(new BigDecimal("41870"), within(CONTROL_TOLERANCE));
    assertThat(mieter4ApartmentAgt(LocalDate.of(2025, 5, 1)))
        .isCloseTo(new BigDecimal("37130"), within(CONTROL_TOLERANCE));
  }

  /** AGT of Mieter4's apartment segment starting on that day (2 persons until 30.04., then 1). */
  private static BigDecimal mieter4ApartmentAgt(LocalDate start) {
    List<BigDecimal> units =
        calculation.result().keyUnits().stream()
            .filter(k -> Objects.equals(k.segment().leaseId(), LEASES.get("Mieter4")))
            .filter(k -> k.segment().rentalUnitId() == EG_R)
            .filter(k -> k.segment().range().start().equals(start))
            .map(k -> k.unitsOf(AllocationMethod.AGT, null))
            .toList();
    assertThat(units).hasSize(1);
    return units.getFirst();
  }

  @Test
  @DisplayName(
      "T-08: heating costs 2,689.53 €, base costs (AGT) 806.86 €, consumption (WVZ) 1,882.67 €")
  void heatingSplit() {
    Map<String, String> expected = expectedTotals();
    HeatingCostSplit split = heatingSplit;

    assertThat(split.heatingCosts().rounded()).isEqualTo(Money.of(expected.get("heating_costs")));
    assertThat(split.baseCosts().rounded()).isEqualTo(Money.of(expected.get("heating_base_costs")));
    assertThat(split.consumptionCosts().rounded())
        .isEqualTo(Money.of(expected.get("heating_consumption_costs")));
  }

  @Test
  @DisplayName("T-09: allocatable costs 11,294.96 €, prepayments 14,560.00 €, balance 3,265.04 €")
  void totals() {
    Map<String, String> expected = expectedTotals();
    SettlementTotals totals = calculation.totals();

    assertThat(totals.allocatedCosts()).isEqualTo(Money.of(expected.get("allocated_costs")));
    assertThat(totals.tenantCostShare()).isEqualTo(Money.of(expected.get("allocated_costs")));
    assertThat(totals.vacancyShare().isZero()).isTrue();
    assertThat(totals.prepaymentsPaid()).isEqualTo(Money.of(expected.get("prepayments")));
    assertThat(totals.prepaymentsDue()).isEqualTo(Money.of(expected.get("prepayments")));
    assertThat(totals.balance()).isEqualTo(Money.of(expected.get("balance")));
  }

  static Stream<Arguments> parties() {
    return read("expected-parties.csv").stream()
        .map(r ->
            Arguments.of(
                r.get("party"),
                Long.parseLong(r.get("usage_days")),
                r.get("cost_share"),
                r.get("prepayments"),
                r.get("balance")));
  }

  @ParameterizedTest(name = "{0}: {2} / {3} / {4}")
  @MethodSource("parties")
  @DisplayName("T-10: cost share / prepayments / credit per party")
  void partyResults(
      String name, long usageDays, String costShare, String prepayments, String balance) {
    PartySettlementResult party = party(name);

    assertThat(party.usageDays()).isEqualTo(usageDays);
    assertThat(party.costShare()).isEqualTo(Money.of(costShare));
    assertThat(party.costShareUnrounded().minus(Money.of(costShare)).abs())
        .matches(diff -> !diff.isGreaterThan(PARTY_TOLERANCE), "≤ 0.01 € (3.8)");
    assertThat(party.prepaymentsPaid()).isEqualTo(Money.of(prepayments));
    assertThat(party.balance()).isEqualTo(Money.of(balance));
    assertThat(party.isCredit()).isTrue();
  }

  @Test
  @DisplayName(
      "T-11: Mieter4 VK-1 191.40 € (2,675 MSE), VK-6 544.84 € (6,074.854 WVZ), GA-1 384.00 € (28,835 NHN)")
  void singlePositionsOfMieter4() {
    PartySettlementResult mieter4 = party("Mieter4");

    PartyCostLine water = line(mieter4, "VK-1");
    assertThat(water.units()).isEqualByComparingTo("2675");
    assertThat(water.share().rounded()).isEqualTo(Money.of("191.40"));
    PartyCostLine heat = line(mieter4, "VK-6");
    assertThat(heat.units()).isEqualByComparingTo("6074.854");
    assertThat(heat.share().rounded()).isEqualTo(Money.of("544.84"));
    PartyCostLine tax = line(mieter4, "GA-1");
    assertThat(tax.units()).isEqualByComparingTo("28835");
    assertThat(tax.share().rounded()).isEqualTo(Money.of("384.00"));
  }

  static Stream<Arguments> shares() {
    return read("expected-shares.csv").stream()
        .map(r ->
            Arguments.of(r.get("code"), r.get("party"), decimal(r, "units"), decimal(r, "share")));
  }

  @ParameterizedTest(name = "{0} {1}: {2} units, {3} €")
  @MethodSource("shares")
  @DisplayName("R-06/3.8: units and share per position and party as in the Excel sheet")
  void sharesAsInExcel(String code, String partyName, BigDecimal units, BigDecimal share) {
    PartyCostLine line = line(party(partyName), code);

    assertThat(line.units()).isCloseTo(units, within(CONTROL_TOLERANCE));
    assertThat(line.share().amount()).isCloseTo(share, within(CONTROL_TOLERANCE));
  }

  @Test
  @DisplayName(
      "T-12: per position |Σ shares − amount| ≤ 0.001 €, Σ units = total units; release allowed")
  void controlTotals() {
    CostAllocation allocation = calculation.allocation();

    assertThat(allocation.problems()).isEmpty();
    assertThat(allocation.lines()).allSatisfy(l -> assertThat(l.controlTotalsMatch()).isTrue());
    assertThat(allocation.lines())
        .allSatisfy(l ->
            assertThat(l.sharesTotal().minus(l.amount()).abs().amount())
                .isLessThanOrEqualTo(CONTROL_TOLERANCE));
    assertThat(calculation.releaseAllowed()).isTrue();
    // VK-7/VK-8: wood pellets have no CO2 costs, so the CO2 lines and the landlord share are 0 €
    assertThat(allocation.lines())
        .filteredOn(
            l -> l.kind() == CostShareKind.CO2_BASE || l.kind() == CostShareKind.CO2_CONSUMPTION)
        .allSatisfy(l -> assertThat(l.amount().isZero()).isTrue());
    assertThat(allocation.co2LandlordShare().isZero()).isTrue();
  }

  /**
   * The party's line of a position: a cost item by its code, or the heating split for VK-5/VK-6.
   */
  private static PartyCostLine line(PartySettlementResult party, String code) {
    List<PartyCostLine> matches = new ArrayList<>();
    for (PartyCostLine line : party.lines()) {
      boolean match =
          switch (code) {
            case "VK-5" -> line.kind() == CostShareKind.HEATING_BASE;
            case "VK-6" -> line.kind() == CostShareKind.HEATING_CONSUMPTION;
            default ->
                line.kind() == CostShareKind.COST_ITEM
                    && Objects.equals(line.costItemId(), COST_ITEMS.get(code).id());
          };
      if (match) {
        matches.add(line);
      }
    }
    assertThat(matches).as("line %s of lease %d", code, party.leaseId()).hasSize(1);
    return matches.getFirst();
  }
}
