package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.costs.InMemoryCostService;
import de.immomaster.lease.ConditionPeriodSummary;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitSummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitType;
import de.immomaster.settlement.PrecheckCheck;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pre-check checklist (F-41) on {@link InMemoryCostService} and stubbed lease and masterdata
 * data. Base scenario 2025: apartment W1 (60 m²) let to V-1 for the whole year with 2 persons,
 * apartment W2 (40 m²) vacant all year; one cost item "Grundsteuer" (NHN, 1,000 €, 2 invoices); a
 * degree-day table; no heating.
 */
class PrecheckTest {

  private static final long PROPERTY = 1;
  private static final int YEAR = 2025;
  private static final DateRange P = DateRange.ofYear(YEAR);
  private static final long W1 = 11;
  private static final long W2 = 12;
  private static final long LEASE = 21;
  private static final long LEASE_UNIT = 31;
  private static final DegreeDayTable TABLE =
      new DegreeDayTable(
          2020,
          List.of(
                  "170", "150", "130", "80", "40", "13.33", "13.33", "13.34", "30", "80", "120",
                  "160")
              .stream()
              .map(BigDecimal::new)
              .toList());

  private final RentalUnitService rentalUnits = mock(RentalUnitService.class);
  private final LeaseService leases = mock(LeaseService.class);
  private final StubFuelService fuel = new StubFuelService();
  private InMemoryCostService costData;

  /** Replaces {@link #costData} as seen by the collector, if set. */
  private CostService costs;

  private final List<RentalUnitSummary> units = new ArrayList<>();
  private final List<LeaseDetails> leaseDetails = new ArrayList<>();

  @BeforeEach
  void baseScenario() {
    units.add(unit(W1, "W1", UnitType.APARTMENT, "60"));
    units.add(unit(W2, "W2", UnitType.APARTMENT, "40"));
    leaseDetails.add(
        lease(
            LEASE,
            "V-1",
            List.of(new LeaseUnitSummary(LEASE_UNIT, LEASE, W1, BigDecimal.ONE, P)),
            List.of(new ConditionPeriodSummary(41, LEASE, P, 2))));
    costData =
        new InMemoryCostService()
            .withDegreeDayTable(TABLE)
            .withCostItems(item(51, "Grundsteuer", AllocationMethod.NHN, "NHN", "1000.00", 2));
    when(rentalUnits.findByProperty(PROPERTY)).thenAnswer(i -> units);
    when(leases.leaseDetailsOfProperty(anyLong(), any())).thenAnswer(i -> leaseDetails);
  }

  private List<PrecheckItem> check() {
    return new Precheck()
        .check(
            new SettlementInputCollector(
                    rentalUnits, leases, fuel, () -> costs == null ? costData : costs)
                .collect(PROPERTY, YEAR, P));
  }

  private PrecheckResult result(Set<String> confirmed) {
    return new PrecheckResult(PROPERTY, YEAR, P, check(), confirmed);
  }

  private List<PrecheckItem> itemsOf(List<PrecheckItem> items, PrecheckCheck check) {
    return items.stream().filter(i -> i.check() == check).toList();
  }

  @Test
  @DisplayName("F-41: complete data gives one OK item per check and allows the calculation")
  void completeData() {
    PrecheckResult result = result(Set.of());

    assertThat(result.items())
        .extracting(PrecheckItem::check)
        .containsExactly(PrecheckCheck.values());
    assertThat(result.items()).allMatch(i -> i.status() == PrecheckStatus.OK);
    assertThat(result.canCalculate()).isTrue();
  }

  @Test
  @DisplayName("F-41: a cost item with the FEST key is an error with a link to the cost items")
  void festKeyIsAnError() {
    costData.withCostItems(item(52, "Hauswart", AllocationMethod.FEST, "FEST", "200.00", 1));

    List<PrecheckItem> keys = itemsOf(check(), PrecheckCheck.ALLOCATION_KEYS);

    assertThat(keys)
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message()).contains("„Hauswart“", "FEST");
          assertThat(i.correctionLink()).isEqualTo("/costs/items/52");
          assertThat(i.key()).isEqualTo("ALLOCATION_KEYS:52");
        });
    assertThat(result(Set.of()).canCalculate()).isFalse();
  }

  @Test
  @DisplayName("F-41: a cost item without invoices is a warning that must be confirmed")
  void itemWithoutInvoicesNeedsConfirmation() {
    costData.withCostItems(item(53, "Gartenpflege", AllocationMethod.NHN, "NHN", "0", 0));

    PrecheckResult open = result(Set.of());
    PrecheckResult confirmed = result(Set.of("INVOICES:none:53"));

    assertThat(open.warnings())
        .singleElement()
        .satisfies(w -> {
          assertThat(w.check()).isEqualTo(PrecheckCheck.INVOICES);
          assertThat(w.message()).contains("„Gartenpflege“", "keine Belege", "0,00 €");
          assertThat(w.key()).isEqualTo("INVOICES:none:53");
        });
    assertThat(open.errors()).isEmpty();
    assertThat(open.canCalculate()).isFalse();
    assertThat(confirmed.unconfirmedWarnings()).isEmpty();
    assertThat(confirmed.canCalculate()).isTrue();
  }

  @Test
  @DisplayName("F-41: invoices that add up to 0 € are a warning too")
  void invoicesSummingToZeroNeedConfirmation() {
    costData.withCostItems(item(54, "Gutschrift", AllocationMethod.NHN, "NHN", "0", 2));

    assertThat(result(Set.of()).warnings())
        .singleElement()
        .satisfies(w -> assertThat(w.message()).contains("ergeben 0,00 €"));
  }

  @Test
  @DisplayName("F-41: non-allocatable cost items are borne by the landlord and not checked")
  void nonAllocatableItemsAreNotChecked() {
    costData.withCostItems(
        new CostItemSummary(
            55,
            PROPERTY,
            YEAR,
            1,
            "Verwaltung",
            null,
            false,
            false,
            "Verwaltung",
            null,
            null,
            null,
            "FEST",
            "Fest",
            AllocationMethod.FEST,
            BigDecimal.ONE,
            0,
            Money.ZERO));

    assertThat(check()).allMatch(i -> i.status() == PrecheckStatus.OK);
  }

  @Test
  @DisplayName("F-41: every user of a WVZ key needs a value, the vacant unit included")
  void missingConsumptionReadingIsAnError() {
    costData
        .withCostItems(item(56, "Kaltwasser", AllocationMethod.WVZ, "KW", "300.00", 1))
        .withConsumptionReadings(reading(61, "KW", W1, LEASE_UNIT, "12"));

    List<PrecheckItem> readings = itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS);

    assertThat(readings)
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message())
              .isEqualTo("Für den Leerstand der Einheit W2 fehlt der Verbrauchswert (KW).");
          assertThat(i.correctionLink()).isEqualTo("/costs/heating?propertyId=1&year=2025");
          assertThat(i.key()).isEqualTo("CONSUMPTION_READINGS:KW:vacancy:12");
        });
  }

  @Test
  @DisplayName("F-41: with heating costs every user needs a heat meter value (key WVZ)")
  void heatingNeedsHeatMeterValues() {
    costData
        .withHeatingCostSplit(heating("1000.00", "NHN"))
        .withConsumptionReadings(reading(62, "WVZ", W2, null, "5"));

    List<PrecheckItem> readings = itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS);

    assertThat(readings)
        .extracting(PrecheckItem::message)
        .containsExactly("Für die Einheit W1 (Vertrag V-1) fehlt der Verbrauchswert (WVZ).");
  }

  @Test
  @DisplayName("F-41: unheated unit without WVZ value does not block the calculation")
  void unheatedUnitNeedsNoReading() {
    long parking = 13;
    long parkingLeaseUnit = 32;
    units.add(unit(parking, "SP1", UnitType.PARKING_SPACE, "0"));
    leaseDetails.add(
        lease(
            22,
            "V-2",
            List.of(new LeaseUnitSummary(parkingLeaseUnit, 22, parking, BigDecimal.ONE, P)),
            List.of(new ConditionPeriodSummary(42, 22, P, 1))));
    units.add(unit(14, "GAR", UnitType.GARAGE, "0")); // vacant all year
    costData
        .withHeatingCostSplit(heating("1000.00", "NHN"))
        .withConsumptionReadings(
            reading(61, "WVZ", W1, LEASE_UNIT, "12"), reading(62, "WVZ", W2, null, "5"));

    PrecheckResult result = result(Set.of());

    assertThat(itemsOf(result.items(), PrecheckCheck.CONSUMPTION_READINGS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.OK);
          assertThat(i.message()).isEqualTo("Für alle Nutzer liegen Verbrauchswerte vor.");
        });
    assertThat(result.canCalculate()).isTrue();
  }

  @Test
  @DisplayName("F-41: another WVZ key (e.g. a water meter) still needs a value on a garage")
  void otherWvzKeyStillNeedsValueOnUnheatedUnit() {
    units.add(unit(14, "GAR", UnitType.GARAGE, "0")); // vacant all year
    costData
        .withCostItems(item(56, "Kaltwasser", AllocationMethod.WVZ, "KW", "300.00", 1))
        .withConsumptionReadings(
            reading(61, "KW", W1, LEASE_UNIT, "12"), reading(62, "KW", W2, null, "5"));

    assertThat(itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.key()).isEqualTo("CONSUMPTION_READINGS:KW:vacancy:14");
        });
  }

  @Test
  @DisplayName("F-41: a missing WVZ value of an apartment still blocks, also for vacancy")
  void apartmentStillNeedsReadingWithUnheatedUnitsPresent() {
    units.add(unit(13, "SP1", UnitType.PARKING_SPACE, "0"));
    costData
        .withHeatingCostSplit(heating("1000.00", "NHN"))
        .withConsumptionReadings(reading(61, "WVZ", W1, LEASE_UNIT, "12"));

    assertThat(itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.key()).isEqualTo("CONSUMPTION_READINGS:WVZ:vacancy:12");
        });
  }

  @Test
  @DisplayName("F-41: a recorded value on an unheated unit is still used for the total units")
  void recordedValueOnUnheatedUnitIsUsed() {
    long parking = 13;
    units.add(unit(parking, "SP1", UnitType.PARKING_SPACE, "0"));
    costData
        .withHeatingCostSplit(heating("1000.00", "NHN"))
        .withConsumptionReadings(
            reading(61, "WVZ", W1, LEASE_UNIT, "0"),
            reading(62, "WVZ", W2, null, "0"),
            reading(63, "WVZ", parking, null, "4"));

    List<PrecheckItem> items = check();

    // the only consumption is on the parking space: no "total units 0" error, no dropped value
    assertThat(itemsOf(items, PrecheckCheck.CONSUMPTION_READINGS))
        .extracting(PrecheckItem::status)
        .containsOnly(PrecheckStatus.OK);
    assertThat(itemsOf(items, PrecheckCheck.TOTAL_UNITS))
        .extracting(PrecheckItem::status)
        .containsOnly(PrecheckStatus.OK);
  }

  @Test
  @DisplayName("F-41: a value for a lease unit without usage in the period is an error")
  void readingWithoutUsageIsAnError() {
    costData
        .withCostItems(item(56, "Kaltwasser", AllocationMethod.WVZ, "KW", "300.00", 1))
        .withConsumptionReadings(
            reading(61, "KW", W1, LEASE_UNIT, "12"),
            reading(63, "KW", W2, null, "0"),
            reading(64, "KW", W2, 99L, "7"));

    List<PrecheckItem> readings = itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS);

    assertThat(readings)
        .singleElement()
        .satisfies(i -> {
          assertThat(i.message()).contains("Einheit W2", "nicht genutzt");
          assertThat(i.key()).isEqualTo("CONSUMPTION_READINGS:reading:64");
        });
    assertThat(itemsOf(check(), PrecheckCheck.TOTAL_UNITS))
        .singleElement()
        .satisfies(i -> assertThat(i.status()).isEqualTo(PrecheckStatus.OK));
  }

  @Test
  @DisplayName("F-41: no WVZ key in use needs no consumption values")
  void noWvzKeyNeedsNoReadings() {
    assertThat(itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS))
        .singleElement()
        .satisfies(
            i -> assertThat(i.message()).isEqualTo("Es werden keine Verbrauchswerte benötigt."));
  }

  @Test
  @DisplayName("F-41: a missing fuel stock at the reference date is an error, reported once")
  void missingFuelStockIsAnError() {
    String message = "Für den 31.12.2025 fehlt die Bestandsablesung (Stichtagsbestand).";
    fuel.problem = message;
    costs = new FailingHeatingCostService(costData, message);

    List<PrecheckItem> items = check();

    assertThat(itemsOf(items, PrecheckCheck.FUEL_STOCK))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message()).isEqualTo(message);
        });
    assertThat(itemsOf(items, PrecheckCheck.HEATING_COSTS))
        .singleElement()
        .satisfies(i -> assertThat(i.status()).isEqualTo(PrecheckStatus.OK));
  }

  @Test
  @DisplayName("F-41: other problems of the heating cost split are reported as heating error")
  void heatingSplitProblemIsAnError() {
    costs = new FailingHeatingCostService(costData, "Der Verbrauchsanteil fehlt.");

    assertThat(itemsOf(check(), PrecheckCheck.HEATING_COSTS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message()).isEqualTo("Der Verbrauchsanteil fehlt.");
        });
  }

  @Test
  @DisplayName("F-41: heating cost items without a heating cost split are an error")
  void heatingItemsWithoutSplit() {
    costData.withCostItems(
        new CostItemSummary(
            57,
            PROPERTY,
            YEAR,
            4,
            "Wartung Heizung",
            4,
            true,
            true,
            "Wartung Heizung",
            null,
            null,
            null,
            "NHN",
            "Wohnfläche",
            AllocationMethod.NHN,
            BigDecimal.ONE,
            1,
            Money.of("166.12")));

    assertThat(itemsOf(check(), PrecheckCheck.HEATING_COSTS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message()).contains("166,12");
        });
  }

  @Test
  @DisplayName("F-41: a year of the period without degree-day table is an error")
  void missingDegreeDayTable() {
    costData =
        new InMemoryCostService()
            .withCostItems(item(58, "Heizung Grund", AllocationMethod.AGT, "AGT", "500.00", 1));

    List<PrecheckItem> items = check();

    assertThat(itemsOf(items, PrecheckCheck.DEGREE_DAYS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message())
              .isEqualTo("Für das Jahr 2025 ist keine Gradtagtabelle hinterlegt.");
          assertThat(i.correctionLink()).isEqualTo("/costs/degree-days");
        });
    // the AGT item is not checked for total units without degree days
    assertThat(itemsOf(items, PrecheckCheck.TOTAL_UNITS))
        .singleElement()
        .satisfies(i -> assertThat(i.status()).isEqualTo(PrecheckStatus.OK));
  }

  @Test
  @DisplayName("F-41: a period across two years needs a table for each year")
  void periodAcrossYears() {
    costData = new InMemoryCostService().withDegreeDayTable(withYear(2025));
    DateRange crossing = DateRange.of(LocalDate.of(2024, 7, 1), LocalDate.of(2025, 6, 30));
    leaseDetails.clear();

    List<PrecheckItem> items =
        new Precheck()
            .check(
                new SettlementInputCollector(
                        rentalUnits, leases, fuel, () -> costs == null ? costData : costs)
                    .collect(PROPERTY, 2025, crossing));

    assertThat(itemsOf(items, PrecheckCheck.DEGREE_DAYS))
        .extracting(PrecheckItem::key)
        .containsExactly("DEGREE_DAYS:2024");
  }

  @Test
  @DisplayName("R-06: a key with total units 0 and an amount > 0 blocks the pre-check")
  void zeroTotalUnitsBlock() {
    leaseDetails.clear();
    leaseDetails.add(
        lease(
            LEASE,
            "V-1",
            List.of(new LeaseUnitSummary(LEASE_UNIT, LEASE, W1, BigDecimal.ONE, P)),
            List.of(new ConditionPeriodSummary(41, LEASE, P, 0))));
    costData.withCostItems(
        item(59, "Müllabfuhr", AllocationMethod.PNZ, "PNZ", "240.00", 1),
        item(60, "Straßenreinigung", AllocationMethod.PNZ, "PNZ", "0", 1));

    List<PrecheckItem> totals = itemsOf(check(), PrecheckCheck.TOTAL_UNITS);

    assertThat(totals)
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message())
              .isEqualTo(
                  "Die Gesamteinheiten des Schlüssels PNZ sind 0, aber die Kostenposition"
                      + " „Müllabfuhr“ soll 240,00 € verteilen.");
          assertThat(i.key()).isEqualTo("TOTAL_UNITS:59");
        });
  }

  @Test
  @DisplayName("R-06: heating consumption costs without any heat meter value block the pre-check")
  void heatingConsumptionWithoutUnitsBlocks() {
    costData
        .withHeatingCostSplit(heating("1000.00", "NHN"))
        .withConsumptionReadings(
            reading(65, "WVZ", W1, LEASE_UNIT, "0"), reading(66, "WVZ", W2, null, "0"));

    List<PrecheckItem> totals = itemsOf(check(), PrecheckCheck.TOTAL_UNITS);

    assertThat(totals)
        .singleElement()
        .satisfies(i -> {
          assertThat(i.key()).isEqualTo("TOTAL_UNITS:heating-consumption");
          assertThat(i.message()).contains("WVZ", "Verbrauchskosten der Heizung", "700,00 €");
        });
  }

  @Test
  @DisplayName("R-06: heating base costs by AGT with no living area block the pre-check")
  void heatingBaseWithoutUnitsBlocks() {
    units.clear();
    units.add(unit(W1, "W1", UnitType.GARAGE, "0"));
    units.add(unit(W2, "W2", UnitType.PARKING_SPACE, "0"));
    costData =
        new InMemoryCostService()
            .withDegreeDayTable(TABLE)
            .withHeatingCostSplit(heating("1000.00", "AGT"))
            .withConsumptionReadings(
                reading(65, "WVZ", W1, LEASE_UNIT, "3"), reading(66, "WVZ", W2, null, "1"));

    assertThat(itemsOf(check(), PrecheckCheck.TOTAL_UNITS))
        .extracting(PrecheckItem::key)
        .containsExactly("TOTAL_UNITS:heating-base");
  }

  @Test
  @DisplayName("F-41: inconsistent lease data is an error; readings and totals are not checked")
  void inconsistentLeaseData() {
    leaseDetails.clear();
    leaseDetails.add(
        lease(
            LEASE,
            "V-1",
            List.of(new LeaseUnitSummary(LEASE_UNIT, LEASE, W1, BigDecimal.ONE, P)),
            List.of()));

    List<PrecheckItem> items = check();

    assertThat(itemsOf(items, PrecheckCheck.USAGE_DATA))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.message()).startsWith("Die Belegung ist unvollständig");
          assertThat(i.message()).doesNotContain("Details", "lease ");
          assertThat(i.correctionLink()).isEqualTo("/properties/1/occupancy");
        });
    assertThat(itemsOf(items, PrecheckCheck.CONSUMPTION_READINGS)).isEmpty();
    assertThat(itemsOf(items, PrecheckCheck.TOTAL_UNITS)).isEmpty();
  }

  @Test
  @DisplayName("F-41: rentable from/until limits the vacancy that needs a consumption value")
  void availabilityLimitsVacancy() {
    units.set(
        1,
        new RentalUnitSummary(
            W2,
            PROPERTY,
            "W2",
            UnitType.APARTMENT,
            null,
            new BigDecimal("40"),
            LocalDate.of(2026, 1, 1),
            null,
            List.of()));
    costData
        .withCostItems(item(56, "Kaltwasser", AllocationMethod.WVZ, "KW", "300.00", 1))
        .withConsumptionReadings(reading(61, "KW", W1, LEASE_UNIT, "12"));

    assertThat(itemsOf(check(), PrecheckCheck.CONSUMPTION_READINGS))
        .singleElement()
        .satisfies(i -> assertThat(i.status()).isEqualTo(PrecheckStatus.OK));
  }

  @Test
  @DisplayName("F-41: a property without fuel data gets a neutral OK for the fuel stock")
  void noFuelData() {
    assertThat(itemsOf(check(), PrecheckCheck.FUEL_STOCK))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.OK);
          assertThat(i.message())
              .isEqualTo("Für die Liegenschaft sind keine Brennstoffdaten erfasst.");
        });
  }

  @Test
  @DisplayName("F-41: a technical failure of the heating split gets a German message")
  void heatingSplitFailureIsGerman() {
    costs = new FailingHeatingCostService(costData, null);

    assertThat(itemsOf(check(), PrecheckCheck.HEATING_COSTS))
        .singleElement()
        .satisfies(
            i -> assertThat(i.message()).startsWith("Die Heizkosten können nicht berechnet"));
  }

  @Test
  @DisplayName("F-41: CO2 costs for tenants without a heating cost split are an error")
  void co2WithoutHeating() {
    costData.withCo2CostSplit(co2("100.00"));

    List<PrecheckItem> items = check();

    assertThat(itemsOf(items, PrecheckCheck.HEATING_COSTS))
        .singleElement()
        .satisfies(i -> {
          assertThat(i.status()).isEqualTo(PrecheckStatus.ERROR);
          assertThat(i.key()).isEqualTo("HEATING_COSTS:co2");
        });
    // the CO2 consumption part is allocated by the heat meters too (R-09)
    assertThat(itemsOf(items, PrecheckCheck.CONSUMPTION_READINGS))
        .extracting(PrecheckItem::status)
        .containsOnly(PrecheckStatus.ERROR);
  }

  @Test
  @DisplayName("R-06: CO2 costs count for the heat meter key even if the heating costs are 0")
  void co2CountsForTotalUnits() {
    costData
        .withHeatingCostSplit(heating("0", "NHN"))
        .withCo2CostSplit(co2("100.00"))
        .withConsumptionReadings(
            reading(65, "WVZ", W1, LEASE_UNIT, "0"), reading(66, "WVZ", W2, null, "0"));

    assertThat(itemsOf(check(), PrecheckCheck.TOTAL_UNITS))
        .extracting(PrecheckItem::key)
        .containsExactly("TOTAL_UNITS:heating-consumption");
  }

  @Test
  @DisplayName("F-41: without cost data the pre-check cannot run")
  void noCostService() {
    SettlementInputCollector collector =
        new SettlementInputCollector(rentalUnits, leases, fuel, () -> null);

    assertThatThrownBy(() -> collector.collect(PROPERTY, YEAR, P))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Kostendaten sind noch nicht verfügbar.");
  }

  // --- fixtures ---

  private static RentalUnitSummary unit(long id, String code, UnitType type, String area) {
    return new RentalUnitSummary(
        id, PROPERTY, code, type, null, new BigDecimal(area), null, null, List.of());
  }

  private static LeaseDetails lease(
      long id,
      String number,
      List<LeaseUnitSummary> leaseUnits,
      List<ConditionPeriodSummary> conditions) {
    return new LeaseDetails(
        new LeaseSummary(id, number, LeaseType.RESIDENTIAL, PROPERTY, P.start(), null, false),
        leaseUnits,
        conditions,
        List.of());
  }

  private static CostItemSummary item(
      long id, String name, AllocationMethod method, String keyCode, String amount, int invoices) {
    return new CostItemSummary(
        id,
        PROPERTY,
        YEAR,
        1,
        name,
        3,
        true,
        false,
        name,
        null,
        null,
        null,
        keyCode,
        keyCode,
        method,
        BigDecimal.ONE,
        invoices,
        Money.of(amount));
  }

  private static ConsumptionReadingSummary reading(
      long id, String key, long unit, Long leaseUnit, String value) {
    return new ConsumptionReadingSummary(
        id, PROPERTY, YEAR, key, unit, leaseUnit, new BigDecimal(value));
  }

  private static HeatingCostSplit heating(String fuelCosts, String baseKey) {
    return HeatingCostSplit.of(
        PROPERTY,
        YEAR,
        Money.of(fuelCosts),
        Money.ZERO,
        BigDecimal.valueOf(70),
        AllocationMethod.valueOf(baseKey));
  }

  /** CO2 costs borne fully by the tenants (landlord share 0 %). */
  private static Co2CostSplit co2(String amount) {
    return Co2CostSplit.of(
        PROPERTY,
        YEAR,
        Money.of(amount),
        new BigDecimal("1000"),
        new BigDecimal("10"),
        BigDecimal.ZERO);
  }

  private static DegreeDayTable withYear(int year) {
    return new DegreeDayTable(year, TABLE.perMille());
  }

  /** Fuel stub: no fuel data, or a problem. */
  private static final class StubFuelService implements FuelService {
    String problem;

    @Override
    public long recordDelivery(
        long propertyId, LocalDate date, String supplier, BigDecimal q, String unit, Money a) {
      throw new UnsupportedOperationException();
    }

    @Override
    public long recordStockReading(
        long propertyId, LocalDate date, BigDecimal q, BigDecimal c, String m, Money v) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<FuelCosts> fuelCosts(long propertyId, int year) {
      if (problem != null) {
        throw new BusinessException(problem);
      }
      return Optional.empty();
    }
  }

  /** Passes everything to the fixture. */
  private static class DelegatingCostService implements CostService {
    private final CostService delegate;

    DelegatingCostService(CostService delegate) {
      this.delegate = delegate;
    }

    @Override
    public List<CostItemSummary> costItems(long propertyId, int year) {
      return delegate.costItems(propertyId, year);
    }

    @Override
    public Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year) {
      return delegate.heatingCostSplit(propertyId, year);
    }

    @Override
    public Optional<Co2CostSplit> co2CostSplit(long propertyId, int year) {
      return delegate.co2CostSplit(propertyId, year);
    }

    @Override
    public List<ConsumptionReadingSummary> consumptionReadings(long propertyId, int year) {
      return delegate.consumptionReadings(propertyId, year);
    }

    @Override
    public Optional<DegreeDayTable> degreeDayTable(int year) {
      return delegate.degreeDayTable(year);
    }
  }

  /** Cost data whose heating cost split fails, as the real one does when fuel data is missing. */
  private static final class FailingHeatingCostService extends DelegatingCostService {
    private final String message;

    FailingHeatingCostService(InMemoryCostService delegate, String message) {
      super(delegate);
      this.message = message;
    }

    @Override
    public Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year) {
      if (message == null) {
        throw new IllegalArgumentException("consumption share must be 50–70 %");
      }
      throw new BusinessException(message);
    }
  }
}
