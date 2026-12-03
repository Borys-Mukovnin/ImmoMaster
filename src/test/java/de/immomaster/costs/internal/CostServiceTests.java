package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

/** The cost data read API (F-42) against a real database; rolled back after each test. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "CLERK")
class CostServiceTests {

  @Autowired CostService costs;
  @Autowired FuelService fuel;
  @Autowired DegreeDayService degreeDays;
  @Autowired JdbcTemplate jdbc;

  /** Real default methods (assertNotLocked) on top of the stubbed isLocked. */
  @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
  }

  /** T-06 data: fuel costs 2025 = 2,175.55 €. */
  private void recordFuel2025() {
    fuel.recordStockReading(
        propertyId,
        LocalDate.parse("2024-12-31"),
        new BigDecimal("9441"),
        new BigDecimal("20000"),
        "MESSUNG",
        Money.of("2862.23"));
    fuel.recordDelivery(
        propertyId,
        LocalDate.parse("2025-03-10"),
        "Pellets GmbH",
        new BigDecimal("8800"),
        "kg",
        Money.of("2587.20"));
    fuel.recordStockReading(
        propertyId, LocalDate.parse("2025-12-31"), new BigDecimal("11065"), null, "MESSUNG", null);
  }

  private long costType(int betrkvNumber) {
    return jdbc.queryForObject(
        "SELECT id FROM cost_type WHERE betrkv_number = ?", Long.class, betrkvNumber);
  }

  private long key(String code) {
    return jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = ?", Long.class, code);
  }

  private long item(long costTypeId, String keyCode, String name, String factor) {
    return jdbc.queryForObject(
        "INSERT INTO cost_item (property_id, year, cost_type_id, allocation_key_id, name,"
            + " allocation_factor) VALUES (?, 2025, ?, ?, ?, ?) RETURNING id",
        Long.class,
        propertyId,
        costTypeId,
        key(keyCode),
        name,
        new BigDecimal(factor));
  }

  private void invoice(long costItemId, String amount) {
    jdbc.update(
        "INSERT INTO invoice (cost_item_id, invoice_date, service_from, service_to, amount)"
            + " VALUES (?, DATE '2025-03-01', DATE '2025-01-01', DATE '2025-12-31', ?)",
        costItemId,
        new BigDecimal(amount));
  }

  /** The T-08 heating ancillary costs 166.12 € + 347.86 € and one non-heating item. */
  private void recordHeatingItems() {
    invoice(item(costType(4), "NHN", "Wartung Heizung", "1"), "166.12");
    long current = item(costType(5), "NHN", "Heizstrom", "1");
    invoice(current, "300.00");
    invoice(current, "47.86");
    invoice(item(costType(8), "NHN", "Müllabfuhr", "1"), "400.00");
  }

  @Test
  @DisplayName(
      "T-08: H 2,689.53 € = fuel 2,175.55 € + 166.12 € + 347.86 €; base (AGT) 806.86 €, WVZ"
          + " 1,882.67 €")
  void referenceHeatingCosts() {
    recordFuel2025();
    recordHeatingItems();

    HeatingCostSplit split = costs.heatingCostSplit(propertyId, 2025).orElseThrow();

    assertThat(split.fuelCosts()).isEqualTo(Money.of("2175.55"));
    assertThat(split.heatingAncillaryCosts()).isEqualTo(Money.of("513.98"));
    assertThat(split.heatingCosts()).isEqualTo(Money.of("2689.53"));
    assertThat(split.heatingConsumptionShare()).isEqualByComparingTo("70");
    assertThat(split.baseCostAllocationKey()).isEqualTo(AllocationMethod.AGT);
    assertThat(split.baseCosts().rounded()).isEqualTo(Money.of("806.86"));
    assertThat(split.consumptionCosts().rounded()).isEqualTo(Money.of("1882.67"));
  }

  @Test
  @DisplayName("R-12: the split stays unrounded; base + consumption = H without a lost cent")
  void unroundedSplit() {
    recordFuel2025();
    recordHeatingItems();

    HeatingCostSplit split = costs.heatingCostSplit(propertyId, 2025).orElseThrow();

    // 2,689.53 × 0.7 = 1,882.671: the third decimal is kept until output
    assertThat(split.consumptionCosts().amount()).isEqualByComparingTo("1882.671");
    assertThat(split.baseCosts().amount()).isEqualByComparingTo("806.859");
    assertThat(split.baseCosts().plus(split.consumptionCosts())).isEqualTo(split.heatingCosts());
  }

  @Test
  @DisplayName("E-06: v and the base-cost key come from the property's heating settings")
  void propertySettings() {
    jdbc.update(
        "UPDATE property SET heating_consumption_share = 50, base_cost_allocation_key = 'NHN'"
            + " WHERE id = ?",
        propertyId);
    recordFuel2025();

    HeatingCostSplit split = costs.heatingCostSplit(propertyId, 2025).orElseThrow();

    assertThat(split.heatingConsumptionShare()).isEqualByComparingTo("50");
    assertThat(split.baseCostAllocationKey()).isEqualTo(AllocationMethod.NHN);
    assertThat(split.heatingCosts()).isEqualTo(Money.of("2175.55"));
    assertThat(split.consumptionCosts()).isEqualTo(Money.of("1087.775"));
    assertThat(split.baseCosts()).isEqualTo(Money.of("1087.775"));
  }

  @Test
  @DisplayName("F-34: heating items count with their allocation factor; no fuel data means 0 €")
  void heatingItemsWithoutFuel() {
    invoice(item(costType(4), "NHN", "Wartung Heizung", "0.5"), "200.00");

    HeatingCostSplit split = costs.heatingCostSplit(propertyId, 2025).orElseThrow();

    assertThat(split.fuelCosts()).isEqualTo(Money.ZERO);
    assertThat(split.heatingAncillaryCosts()).isEqualTo(Money.of("100.00"));
    assertThat(split.heatingCosts()).isEqualTo(Money.of("100.00"));
  }

  @Test
  @DisplayName(
      "F-34: heating items of non-allocatable cost types are borne by the landlord, not in H")
  void nonAllocatableHeatingItem() {
    invoice(item(costType(4), "NHN", "Wartung Heizung", "1"), "166.12");
    long landlordType =
        jdbc.queryForObject(
            "INSERT INTO cost_type (name, allocatable, heating) VALUES ('Tankreinigung', false, true)"
                + " RETURNING id",
            Long.class);
    invoice(item(landlordType, "NHN", "Tankreinigung", "1"), "80.00");

    HeatingCostSplit split = costs.heatingCostSplit(propertyId, 2025).orElseThrow();

    assertThat(split.heatingAncillaryCosts()).isEqualTo(Money.of("166.12"));
  }

  @Test
  @DisplayName("F-34: no fuel data and no heating items means no heating costs")
  void noHeatingData() {
    invoice(item(costType(8), "NHN", "Müllabfuhr", "1"), "400.00");

    assertThat(costs.heatingCostSplit(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName("F-34: fuel costs that cannot be calculated are reported, not taken as 0 €")
  void missingClosingStock() {
    recordFuel2025();
    fuel.recordDelivery(
        propertyId,
        LocalDate.parse("2026-02-01"),
        null,
        new BigDecimal("100"),
        "kg",
        Money.of("50.00"));

    assertThatThrownBy(() -> costs.heatingCostSplit(propertyId, 2026))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("F-42: cost items with invoice count and sum, ordered by BetrKV number then name")
  void costItems() {
    recordHeatingItems();
    item(costType(8), "NHN", "Abfall Sperrmüll", "1");

    assertThat(costs.costItems(propertyId, 2025))
        .extracting(
            CostItemSummary::betrkvNumber,
            CostItemSummary::name,
            CostItemSummary::heating,
            CostItemSummary::invoiceCount,
            CostItemSummary::amount)
        .containsExactly(
            tuple(4, "Wartung Heizung", true, 1, Money.of("166.12")),
            tuple(5, "Heizstrom", true, 2, Money.of("347.86")),
            tuple(8, "Abfall Sperrmüll", false, 0, Money.ZERO),
            tuple(8, "Müllabfuhr", false, 1, Money.of("400.00")));
    assertThat(costs.costItems(propertyId, 2024)).isEmpty();
  }

  @Test
  @DisplayName("F-36: consumption readings with key code, lease unit or vacancy")
  void consumptionReadings() {
    long unit =
        jdbc.queryForObject(
            "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
                + " VALUES (?, 'EG_L', 'APARTMENT', 80.00) RETURNING id",
            Long.class,
            propertyId);
    jdbc.update(
        "INSERT INTO consumption_reading (property_id, year, allocation_key_id, rental_unit_id,"
            + " reading_value) VALUES (?, 2025, ?, ?, 12.5)",
        propertyId,
        key("WVZ"),
        unit);

    assertThat(costs.consumptionReadings(propertyId, 2025))
        .singleElement()
        .satisfies(reading -> {
          assertThat(reading.allocationKeyCode()).isEqualTo("WVZ");
          assertThat(reading.rentalUnitId()).isEqualTo(unit);
          assertThat(reading.isVacancy()).isTrue();
          assertThat(reading.value()).isEqualByComparingTo("12.5");
        });
    assertThat(costs.consumptionReadings(propertyId, 2024))
        .extracting(ConsumptionReadingSummary::id)
        .isEmpty();
  }

  private void livingArea(String area) {
    jdbc.update(
        "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
            + " VALUES (?, 'CO2', 'APARTMENT', ?)",
        propertyId,
        new BigDecimal(area));
  }

  private void co2Cost(String amount, String emissionsKg) {
    jdbc.update(
        "INSERT INTO co2_cost (property_id, year, amount, emissions_kg) VALUES (?, 2025, ?, ?)",
        propertyId,
        new BigDecimal(amount),
        new BigDecimal(emissionsKg));
  }

  @Test
  @DisplayName("T-23: 19 kg/m²·a, CO2 costs 1,000 € → landlord 200.00 € (20 %), tenant 800.00 €")
  void co2Reference() {
    livingArea("50.00");
    co2Cost("1000.00", "950");

    Co2CostSplit split = costs.co2CostSplit(propertyId, 2025).orElseThrow();

    assertThat(split.specificEmissions()).isEqualByComparingTo("19");
    assertThat(split.landlordSharePercent()).isEqualByComparingTo("20");
    assertThat(split.landlordShare()).isEqualTo(Money.of("200.00"));
    assertThat(split.tenantShare()).isEqualTo(Money.of("800.00"));
  }

  @Test
  @DisplayName("R-09: the seeded tier table: 11.99 kg/m²·a → 0 %, 12.00 kg/m²·a → 10 %")
  void co2TierBoundaryFromSeed() {
    livingArea("100.00");
    co2Cost("500.00", "1199");
    assertThat(costs.co2CostSplit(propertyId, 2025).orElseThrow().landlordSharePercent())
        .isEqualByComparingTo("0");

    jdbc.update(
        "INSERT INTO co2_cost (property_id, year, amount, emissions_kg) VALUES (?, 2026, 500, 1200)",
        propertyId);
    assertThat(costs.co2CostSplit(propertyId, 2026).orElseThrow().landlordSharePercent())
        .isEqualByComparingTo("10");
  }

  @Test
  @DisplayName("T-23/E-07: wood pellets have CO2 costs of 0.00 €, reported even without a record")
  void co2WoodPellets() {
    jdbc.update("UPDATE property SET fuel_type = 'Holzpellets' WHERE id = ?", propertyId);

    Co2CostSplit withoutRecord = costs.co2CostSplit(propertyId, 2025).orElseThrow();
    assertThat(withoutRecord.amount()).isEqualTo(Money.ZERO);
    assertThat(withoutRecord.tenantShare()).isEqualTo(Money.ZERO);

    livingArea("50.00");
    co2Cost("0.00", "950");
    Co2CostSplit recorded = costs.co2CostSplit(propertyId, 2025).orElseThrow();
    assertThat(recorded.amount()).isEqualTo(Money.ZERO);
    assertThat(recorded.landlordShare()).isEqualTo(Money.ZERO);
    assertThat(recorded.emissionsKg()).isEqualByComparingTo("950");
    assertThat(recorded.specificEmissions()).isEqualByComparingTo("19");
  }

  @Test
  @DisplayName("E-07: a CO2 amount recorded for a wood fuel is refused, not dropped silently")
  void co2AmountForWoodFuel() {
    jdbc.update("UPDATE property SET fuel_type = 'Erdgas + Holz' WHERE id = ?", propertyId);
    livingArea("50.00");
    co2Cost("1000.00", "950");

    assertThatThrownBy(() -> costs.co2CostSplit(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageStartingWith("Für Holzbrennstoffe fallen keine CO2-Kosten an.");
  }

  @Test
  @DisplayName("F-35: without CO2 data and without wood fuel there is no split")
  void co2NoData() {
    jdbc.update("UPDATE property SET fuel_type = 'Heizöl' WHERE id = ?", propertyId);

    assertThat(costs.co2CostSplit(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName("R-09: emissions on a property without living area cannot be split")
  void co2WithoutLivingArea() {
    co2Cost("100.00", "50");

    assertThatThrownBy(() -> costs.co2CostSplit(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("keine Wohnfläche");
  }

  @Test
  @DisplayName("R-09: no emissions means tier 0 %, also without living area")
  void co2WithoutEmissions() {
    co2Cost("100.00", "0");

    Co2CostSplit split = costs.co2CostSplit(propertyId, 2025).orElseThrow();
    assertThat(split.landlordShare()).isEqualTo(Money.ZERO);
    assertThat(split.tenantShare()).isEqualTo(Money.of("100.00"));
  }

  @Test
  @DisplayName("F-37: the degree-day table is the one valid in the year")
  void degreeDayTable() {
    assertThat(costs.degreeDayTable(2025)).isEqualTo(degreeDays.tableFor(2025));
  }
}
