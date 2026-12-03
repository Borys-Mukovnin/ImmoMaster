package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostDataChangedEvent;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/**
 * The costs entities map the baseline schema (Hibernate validates it at startup) and can be saved
 * and read back. Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
class CostsPersistenceTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired CostTypeRepository costTypes;
  @Autowired AllocationKeyRepository allocationKeys;
  @Autowired CostItemRepository costItems;
  @Autowired InvoiceRepository invoices;
  @Autowired FuelDeliveryRepository fuelDeliveries;
  @Autowired FuelStockReadingRepository fuelStockReadings;
  @Autowired Co2CostRepository co2Costs;
  @Autowired ConsumptionReadingRepository consumptionReadings;
  @Autowired DegreeDayFactorRepository degreeDayFactors;
  @Autowired CostDataChangedPublisher publisher;
  @Autowired ApplicationEvents events;

  private long propertyId;
  private long rentalUnitId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
    rentalUnitId =
        jdbc.queryForObject(
            "INSERT INTO rental_unit (property_id, code, unit_type, living_area)"
                + " VALUES (?, 'EG_L', 'APARTMENT', 80.00) RETURNING id",
            Long.class,
            propertyId);
  }

  private void flushAndClear() {
    em.flush();
    em.clear();
  }

  private CostItem newItem(String name, int betrkv, String keyCode) {
    CostItem item =
        new CostItem(
            propertyId,
            2025,
            costTypes.findByBetrkvNumber(betrkv).orElseThrow(),
            allocationKeys.findByCode(keyCode).orElseThrow(),
            name);
    return costItems.save(item);
  }

  @Test
  @DisplayName("F-30: the 17 BetrKV cost types and 7 allocation keys are seeded and readable")
  void seedData() {
    List<CostType> types = costTypes.findAllByOrderByBetrkvNumberAscNameAsc();
    assertThat(types).hasSize(17);
    assertThat(types.getFirst().getBetrkvNumber()).isEqualTo(1);
    assertThat(costTypes.findByBetrkvNumber(4))
        .get()
        .extracting(CostType::isHeating)
        .isEqualTo(true);
    assertThat(costTypes.existsByNameIgnoreCase("WASSERVERSORGUNG")).isTrue();

    assertThat(allocationKeys.findAllByOrderByCodeAsc())
        .extracting(AllocationKey::getAllocationMethod)
        .containsExactlyInAnyOrder(AllocationMethod.values());
    assertThat(allocationKeys.findByCode("WVZ"))
        .get()
        .extracting(AllocationKey::getName)
        .isNotNull();
  }

  @Test
  @DisplayName("F-31/F-32: cost items and invoices round-trip; item amount = sum of invoices")
  void costItemsAndInvoices() {
    CostItem water = newItem("Wasser", 2, "NHN");
    water.setAllocationFactor(new BigDecimal("0.5"));
    water.setCostGroup("Wasser/Abwasser");
    water.setContractor("Stadtwerke");
    water.setReference("V-123");
    CostItem empty = newItem("Hausreinigung", 9, "NHN");
    invoices.save(
        new Invoice(
            water,
            LocalDate.of(2025, 3, 1),
            "R-1",
            DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 2, 28)),
            Money.of("120.50")));
    invoices.save(
        new Invoice(
            water,
            LocalDate.of(2026, 1, 12),
            "R-2",
            DateRange.of(LocalDate.of(2025, 3, 1), LocalDate.of(2025, 12, 31)),
            Money.of("479.50")));
    flushAndClear();

    List<CostItem> items = costItems.findByPropertyIdAndYearOrderByNameAsc(propertyId, 2025);
    assertThat(items).extracting(CostItem::getName).containsExactly("Hausreinigung", "Wasser");
    CostItem loaded = items.get(1);
    assertThat(loaded.getAllocationFactor()).isEqualByComparingTo("0.5");
    assertThat(loaded.getCostType().getBetrkvNumber()).isEqualTo(2);
    assertThat(loaded.getAllocationKey().getCode()).isEqualTo("NHN");
    assertThat(loaded.getCostGroup()).isEqualTo("Wasser/Abwasser");
    assertThat(loaded.getContractor()).isEqualTo("Stadtwerke");
    assertThat(loaded.getReference()).isEqualTo("V-123");
    assertThat(loaded.getPropertyId()).isEqualTo(propertyId);
    assertThat(loaded.getYear()).isEqualTo(2025);

    List<InvoiceRepository.InvoiceTotal> totals = invoices.totalsPerCostItem(propertyId, 2025);
    assertThat(totals).hasSize(2);
    InvoiceRepository.InvoiceTotal waterTotal =
        totals.stream().filter(t -> t.getCostItemId().equals(water.getId())).findFirst().get();
    assertThat(waterTotal.getInvoiceCount()).isEqualTo(2);
    assertThat(waterTotal.getTotal()).isEqualByComparingTo("600.00");
    InvoiceRepository.InvoiceTotal emptyTotal =
        totals.stream().filter(t -> t.getCostItemId().equals(empty.getId())).findFirst().get();
    assertThat(emptyTotal.getInvoiceCount()).isZero();
    assertThat(emptyTotal.getTotal()).isEqualByComparingTo("0");
    Invoice first = invoices.findByCostItemIdOrderByInvoiceDateAscIdAsc(loaded.getId()).getFirst();
    assertThat(first.getServicePeriod())
        .isEqualTo(DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 2, 28)));
    assertThat(first.getInvoiceNumber()).isEqualTo("R-1");
    assertThat(first.getInvoiceDate()).isEqualTo(LocalDate.of(2025, 3, 1));
    assertThat(first.getFilePath()).isNull();
    assertThat(first.getCostItem().getId()).isEqualTo(loaded.getId());
    assertThat(invoices.findByPropertyAndYear(propertyId, 2025)).hasSize(2);
    List<InvoiceRepository.MonthlyTotal> months =
        invoices.totalsPerMonth(propertyId, LocalDate.of(2025, 1, 1), LocalDate.of(2026, 12, 31));
    assertThat(months)
        .extracting(m -> m.getYear() * 100 + m.getMonth())
        .containsExactly(202503, 202601);
    assertThat(months.getLast().getTotal()).isEqualByComparingTo("479.50");
  }

  @Test
  @DisplayName("F-31: allocation factor must be positive; invoices need a closed service period")
  void entityGuards() {
    CostItem item = newItem("Wasser", 2, "NHN");
    assertThatThrownBy(() -> item.setAllocationFactor(BigDecimal.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new Invoice(
                item,
                LocalDate.of(2025, 1, 1),
                null,
                DateRange.from(LocalDate.of(2025, 1, 1)),
                Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName(
      "R-12/BR-09: amounts must be whole cents; fuel and CO2 not negative, credit notes allowed")
  void amountGuards() {
    CostItem item = newItem("Wasser", 2, "NHN");
    DateRange year = DateRange.ofYear(2025);
    LocalDate day = LocalDate.of(2025, 1, 1);
    assertThatThrownBy(() -> new Invoice(item, day, null, year, Money.of("1.005")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cents");
    // credit notes may be negative
    assertThat(new Invoice(item, day, null, year, Money.of("-12.30")).getAmount())
        .isEqualTo(Money.of("-12.30"));
    assertThat(new Invoice(item, day, null, year, Money.of("1.500")).getAmount())
        .isEqualTo(Money.of("1.5"));
    assertThatThrownBy(
            () -> new FuelDelivery(propertyId, day, null, BigDecimal.ZERO, "kg", Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new FuelDelivery(propertyId, day, null, BigDecimal.ONE, "kg", Money.of("0.001")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Co2Cost(propertyId, 2025, Money.of("-1"), BigDecimal.ONE))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Co2Cost(propertyId, 2025, Money.ZERO, new BigDecimal("-1")))
        .isInstanceOf(IllegalArgumentException.class);
    FuelStockReading reading = new FuelStockReading(propertyId, day, BigDecimal.ONE);
    assertThatThrownBy(() -> reading.setStockValue(Money.of("3273.8812")))
        .isInstanceOf(IllegalArgumentException.class);
    reading.setStockValue(null);
    assertThat(reading.getStockValue()).isNull();
  }

  @Test
  @DisplayName("F-85: every save increments the version used for optimistic locking")
  void versionIncrements() {
    CostItem item = newItem("Wasser", 2, "NHN");
    flushAndClear();
    long before = costItems.findById(item.getId()).orElseThrow().getVersion();
    CostItem loaded = costItems.findById(item.getId()).orElseThrow();
    loaded.setContractor("Neu");
    flushAndClear();
    assertThat(costItems.findById(item.getId()).orElseThrow().getVersion()).isEqualTo(before + 1);
  }

  @Test
  @DisplayName("F-33: fuel deliveries and stock readings round-trip in date order")
  void fuel() {
    fuelDeliveries.save(
        new FuelDelivery(
            propertyId,
            LocalDate.of(2025, 10, 1),
            "Pellets GmbH",
            new BigDecimal("1000.000"),
            "kg",
            Money.of("400.00")));
    fuelDeliveries.save(
        new FuelDelivery(
            propertyId,
            LocalDate.of(2025, 3, 1),
            null,
            new BigDecimal("2000"),
            "kg",
            Money.of("700")));
    FuelStockReading opening =
        new FuelStockReading(propertyId, LocalDate.of(2024, 12, 31), new BigDecimal("1000"));
    opening.setStockValue(Money.of("300.00"));
    opening.setCapacity(new BigDecimal("5000"));
    opening.setDeterminationMethod("MEASURED");
    fuelStockReadings.save(opening);
    fuelStockReadings.save(
        new FuelStockReading(propertyId, LocalDate.of(2025, 12, 31), new BigDecimal("1500")));
    flushAndClear();

    List<FuelDelivery> deliveries =
        fuelDeliveries.findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
            propertyId, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31));
    assertThat(deliveries)
        .extracting(FuelDelivery::getAmount)
        .containsExactly(Money.of("700"), Money.of("400"));
    FuelDelivery last = deliveries.getLast();
    assertThat(last.getSupplier()).isEqualTo("Pellets GmbH");
    assertThat(last.getQuantity()).isEqualByComparingTo("1000");
    assertThat(last.getUnit()).isEqualTo("kg");
    assertThat(last.getDeliveryDate()).isEqualTo(LocalDate.of(2025, 10, 1));
    assertThat(last.getPropertyId()).isEqualTo(propertyId);

    FuelStockReading start =
        fuelStockReadings
            .findFirstByPropertyIdAndReadingDateLessThanEqualOrderByReadingDateDesc(
                propertyId, LocalDate.of(2025, 1, 1))
            .orElseThrow();
    assertThat(start.getReadingDate()).isEqualTo(LocalDate.of(2024, 12, 31));
    assertThat(start.getQuantity()).isEqualByComparingTo("1000");
    assertThat(start.getStockValue()).isEqualTo(Money.of("300"));
    assertThat(start.getCapacity()).isEqualByComparingTo("5000");
    assertThat(start.getDeterminationMethod()).isEqualTo("MEASURED");
    assertThat(start.getPropertyId()).isEqualTo(propertyId);
    assertThat(
            fuelStockReadings.findByPropertyIdAndReadingDate(
                propertyId, LocalDate.of(2025, 12, 31)))
        .get()
        .extracting(FuelStockReading::getStockValue)
        .isNull();
    assertThat(fuelStockReadings.findByPropertyIdOrderByReadingDateAsc(propertyId)).hasSize(2);
  }

  @Test
  @DisplayName("F-35: CO2 costs round-trip, one record per property and year")
  void co2() {
    co2Costs.save(new Co2Cost(propertyId, 2025, Money.of("1000.00"), new BigDecimal("19000")));
    flushAndClear();
    Co2Cost loaded = co2Costs.findByPropertyIdAndYear(propertyId, 2025).orElseThrow();
    assertThat(loaded.getAmount()).isEqualTo(Money.of("1000"));
    assertThat(loaded.getEmissionsKg()).isEqualByComparingTo("19000");
    assertThat(loaded.getYear()).isEqualTo(2025);
    assertThat(loaded.getPropertyId()).isEqualTo(propertyId);
    assertThat(co2Costs.findByPropertyIdAndYear(propertyId, 2024)).isEmpty();
  }

  @Test
  @DisplayName("F-36: consumption readings round-trip; negative values are rejected")
  void consumption() {
    AllocationKey wvz = allocationKeys.findByCode("WVZ").orElseThrow();
    ConsumptionReading vacancy =
        new ConsumptionReading(propertyId, 2025, wvz, rentalUnitId, null, new BigDecimal("12.5"));
    consumptionReadings.save(vacancy);
    flushAndClear();
    ConsumptionReading loaded =
        consumptionReadings
            .findByPropertyIdAndYearOrderByRentalUnitIdAsc(propertyId, 2025)
            .getFirst();
    assertThat(loaded.getReadingValue()).isEqualByComparingTo("12.5");
    assertThat(loaded.getAllocationKey().getCode()).isEqualTo("WVZ");
    assertThat(loaded.getRentalUnitId()).isEqualTo(rentalUnitId);
    assertThat(loaded.getLeaseUnitId()).isNull();
    assertThat(loaded.getSource()).isEqualTo(ConsumptionReading.SOURCE_MANUAL);
    assertThat(loaded.getYear()).isEqualTo(2025);
    assertThat(loaded.getPropertyId()).isEqualTo(propertyId);
    assertThatThrownBy(() -> loaded.setReadingValue(new BigDecimal("-1")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("F-37: degree-day rows are stored per validity year and found for later years")
  void degreeDays() {
    for (int month = 1; month <= 12; month++) {
      degreeDayFactors.save(
          new DegreeDayFactor(2020, month, new BigDecimal(month <= 4 ? "100" : "75")));
    }
    flushAndClear();
    List<DegreeDayFactor> rows = degreeDayFactors.findByValidFromYearOrderByMonthAsc(2020);
    assertThat(rows).hasSize(12);
    assertThat(rows.getFirst().getMonth()).isEqualTo(1);
    assertThat(rows.getFirst().getPerMille()).isEqualByComparingTo("100");
    assertThat(rows.getFirst().getValidFromYear()).isEqualTo(2020);
    assertThat(degreeDayFactors.findValidFromYearFor(2025)).contains(2020);
    assertThat(degreeDayFactors.findValidFromYears()).contains(2020);
  }

  @Test
  @DisplayName("2.3.3: CostDataChangedEvent is published for a property and year")
  void publishesEvent() {
    publisher.changed(propertyId, 2025);
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
  }
}
