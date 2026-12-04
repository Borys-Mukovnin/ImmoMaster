package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelEntryService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.FuelStockReadingDetails;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

/** Fuel service against a real database; each test runs in a rolled-back transaction. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class FuelServiceTests {

  @Autowired FuelService fuel;
  @Autowired FuelEntryService entries;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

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

  private static BigDecimal bd(String value) {
    return new BigDecimal(value);
  }

  private static LocalDate d(String iso) {
    return LocalDate.parse(iso);
  }

  /** T-06 data: first opening stock 31.12.2024 with value, one delivery, closing 31.12.2025. */
  private void recordReferenceYear() {
    fuel.recordStockReading(
        propertyId, d("2024-12-31"), bd("9441"), bd("20000"), "MESSUNG", Money.of("2862.23"));
    fuel.recordDelivery(
        propertyId, d("2025-03-10"), "Pellets GmbH", bd("8800"), "kg", Money.of("2587.20"));
    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("11065"), null, "MESSUNG", null);
  }

  @Test
  @DisplayName("T-06: fuel costs 2025 = 2,175.55 € from readings and deliveries in the database")
  void referenceYear() {
    recordReferenceYear();
    FuelCosts costs = fuel.fuelCosts(propertyId, 2025).orElseThrow();
    assertThat(costs.consumption()).isEqualByComparingTo("7176");
    assertThat(costs.closingValue()).isEqualTo(Money.of("3273.88"));
    assertThat(costs.fuelCosts()).isEqualTo(Money.of("2175.55"));
    assertThat(fuel.fuelCosts(propertyId, 2023)).isEmpty();
  }

  @Test
  @DisplayName("F-33: the closing stock of 2025 is automatically the opening stock of 2026")
  void carryOver() {
    recordReferenceYear();
    fuel.recordStockReading(propertyId, d("2026-12-31"), bd("5000"), null, null, null);
    FuelCosts costs2026 = fuel.fuelCosts(propertyId, 2026).orElseThrow();
    assertThat(costs2026.openingQuantity()).isEqualByComparingTo("11065");
    assertThat(costs2026.openingValue()).isEqualTo(Money.of("3273.88"));
    assertThat(costs2026.consumption()).isEqualByComparingTo("6065");
    // both years together cost exactly opening value + deliveries − final closing value
    FuelCosts costs2025 = fuel.fuelCosts(propertyId, 2025).orElseThrow();
    assertThat(costs2025.fuelCosts().plus(costs2026.fuelCosts()))
        .isEqualTo(Money.of("2862.23").plus(Money.of("2587.20")).minus(costs2026.closingValue()));
  }

  @Test
  @DisplayName("F-33: a later change in 2025 flows into 2026 and notifies both years")
  void changeInEarlierYearFlowsIntoLaterYears() {
    recordReferenceYear();
    fuel.recordStockReading(propertyId, d("2026-12-31"), bd("5000"), null, null, null);
    Money before = fuel.fuelCosts(propertyId, 2026).orElseThrow().openingValue();

    // a second 2025 delivery entered afterwards at a higher price; closing 2025 rises too
    fuel.recordDelivery(propertyId, d("2025-11-01"), null, bd("1000"), "kg", Money.of("500"));
    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("12065"), null, null, null);

    FuelCosts costs2026 = fuel.fuelCosts(propertyId, 2026).orElseThrow();
    assertThat(costs2026.openingValue()).isNotEqualTo(before);
    // 1,000 kg × 0.50 + 8,800 kg (2,587.20 €) + 2,265 kg from the opening stock (686.68 €)
    assertThat(costs2026.openingValue()).isEqualTo(Money.of("3773.88"));
    assertThat(events.stream(CostDataChangedEvent.class))
        .contains(
            new CostDataChangedEvent(propertyId, 2025),
            new CostDataChangedEvent(propertyId, 2026),
            new CostDataChangedEvent(propertyId, 2027));
  }

  @Test
  @DisplayName("F-33: re-entering a reading replaces it and keeps value and capacity; empty start")
  void replaceReadingAndEmptyStart() {
    long first =
        fuel.recordStockReading(propertyId, d("2024-12-31"), bd("0"), bd("500"), null, Money.ZERO);
    long second = fuel.recordStockReading(propertyId, d("2024-12-31"), bd("0"), null, null, null);
    assertThat(second).isEqualTo(first);
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, d("2024-12-31"), bd("501"), null, null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Lagerkapazität");

    fuel.recordDelivery(propertyId, d("2025-02-01"), null, bd("200"), "l", Money.of("150"));
    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("80"), null, null, null);
    FuelCosts costs = fuel.fuelCosts(propertyId, 2025).orElseThrow();
    assertThat(costs.openingQuantity()).isEqualByComparingTo("0");
    assertThat(costs.consumption()).isEqualByComparingTo("120");
    assertThat(costs.fuelCosts()).isEqualTo(Money.of("90"));
  }

  @Test
  @DisplayName("F-33: a value is only allowed for the first opening stock on 31.12.")
  void valueOnlyForFirstOpeningStock() {
    assertThatThrownBy(() ->
            fuel.recordStockReading(
                propertyId, d("2025-01-01"), bd("10"), null, null, Money.of("5")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("ersten Anfangsbestand");
    recordReferenceYear();
    assertThatThrownBy(() ->
            fuel.recordStockReading(
                propertyId, d("2025-12-31"), bd("11065"), null, null, Money.of("1")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("ersten Anfangsbestand");
  }

  @Test
  @DisplayName("F-33/R-08: missing or unvalued readings and negative consumption are reported")
  void incompleteData() {
    fuel.recordDelivery(propertyId, d("2025-02-01"), null, bd("200"), "l", Money.of("150"));
    assertThatThrownBy(() -> fuel.fuelCosts(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("31.12.2025");

    // first opening stock without value
    fuel.recordStockReading(propertyId, d("2024-12-31"), bd("100"), null, null, null);
    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("50"), null, null, null);
    assertThatThrownBy(() -> fuel.fuelCosts(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Wert des Bestands");

    // negative consumption is rejected when the closing stock is entered
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, d("2025-12-31"), bd("301"), null, null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("negativer Verbrauch");
  }

  @Test
  @DisplayName("F-33: a missing 31.12. reading between two years is reported")
  void missingYearInBetween() {
    fuel.recordStockReading(propertyId, d("2023-12-31"), bd("100"), null, null, Money.of("50"));
    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("100"), null, null, null);
    assertThatThrownBy(() -> fuel.fuelCosts(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("31.12.2024");
  }

  @Test
  @DisplayName("F-33/BR-09: invalid deliveries and readings are rejected with German messages")
  void validation() {
    LocalDate day = d("2025-01-10");
    assertThatThrownBy(() -> fuel.recordDelivery(propertyId, null, null, bd("1"), "kg", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Lieferdatum");
    assertThatThrownBy(() -> fuel.recordDelivery(propertyId, day, null, bd("0"), "kg", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Liefermenge");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, day, null, bd("1.0001"), "kg", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Nachkommastellen");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, day, null, bd("1"), "kg", Money.of("-1")))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> fuel.recordDelivery(propertyId, day, null, bd("1"), " ", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Einheit");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, day, null, bd("1"), "kg", Money.of("1.005")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Cent");
    assertThatThrownBy(() -> fuel.recordStockReading(propertyId, null, bd("1"), null, null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Stichtag");
    assertThatThrownBy(() -> fuel.recordStockReading(propertyId, day, bd("-1"), null, null, null))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> fuel.recordStockReading(propertyId, day, bd("1"), bd("0"), null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Lagerkapazität");
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, day, bd("101"), bd("100"), null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Lagerkapazität");
    assertThatThrownBy(() ->
            fuel.recordStockReading(
                propertyId, d("2024-12-31"), bd("1"), null, null, Money.of("-1")))
        .isInstanceOf(BusinessException.class);
    assertThat(fuel.recordDelivery(propertyId, day, null, bd("1"), "kg", Money.ZERO)).isPositive();
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
  }

  @Test
  @DisplayName("BR-08: a change is rejected if its day or any later day is in a released period")
  void settlementLock() {
    // 2026 is released, 2025 is not: changing 2025 would change the opening stock of 2026
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(
            eq(propertyId), argThat((DateRange r) -> r.contains(d("2026-06-01")) || r.isOpen()));
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, d("2025-03-10"), null, bd("1"), "kg", Money.ZERO))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, d("2025-12-31"), bd("1"), null, null, null))
        .isInstanceOf(SettlementPeriodLockedException.class);
    when(lock.isLocked(anyLong(), any(DateRange.class))).thenReturn(false);
    assertThat(fuel.recordDelivery(propertyId, d("2025-03-10"), null, bd("1"), "kg", Money.ZERO))
        .isPositive();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: management may read fuel costs but not change fuel data")
  void managementReadOnly() {
    assertThat(fuel.fuelCosts(propertyId, 2025)).isEmpty();
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, d("2025-03-10"), null, bd("1"), "kg", Money.ZERO))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, d("2025-12-31"), bd("1"), null, null, null))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @DisplayName("F-33: entries of a year are listed in FIFO order, readings from opening to closing")
  void listEntries() {
    recordReferenceYear();
    fuel.recordDelivery(propertyId, d("2025-01-05"), " ", bd("10"), " kg ", Money.of("3"));
    fuel.recordDelivery(propertyId, d("2026-01-05"), null, bd("10"), "kg", Money.of("3"));

    assertThat(entries.deliveries(propertyId, 2025))
        .extracting(
            FuelDeliveryDetails::deliveryDate,
            FuelDeliveryDetails::supplier,
            FuelDeliveryDetails::unit)
        .containsExactly(
            tuple(d("2025-01-05"), null, "kg"), tuple(d("2025-03-10"), "Pellets GmbH", "kg"));
    assertThat(entries.stockReadings(propertyId, 2025))
        .extracting(
            FuelStockReadingDetails::readingDate, FuelStockReadingDetails::firstOpeningStock)
        .containsExactly(tuple(d("2024-12-31"), true), tuple(d("2025-12-31"), false));
    assertThat(entries.stockReadings(propertyId, 2026))
        .extracting(
            FuelStockReadingDetails::readingDate, FuelStockReadingDetails::firstOpeningStock)
        .containsExactly(tuple(d("2025-12-31"), false));
  }

  @Test
  @DisplayName(
      "F-33: a corrected delivery changes the fuel costs and notifies all years it touched")
  void updateDelivery() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = entries.deliveries(propertyId, 2025).getFirst();
    events.clear();

    entries.updateDelivery(
        propertyId,
        delivery.id(),
        d("2025-03-11"),
        "Neu",
        bd("8800"),
        "kg",
        Money.of("2000"),
        version(delivery));

    assertThat(fuel.fuelCosts(propertyId, 2025).orElseThrow().deliveredAmount())
        .isEqualTo(Money.of("2000"));
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(
            new CostDataChangedEvent(propertyId, 2025), new CostDataChangedEvent(propertyId, 2026));

    events.clear();
    entries.updateDelivery(
        propertyId,
        delivery.id(),
        d("2028-01-02"),
        "Neu",
        bd("8800"),
        "kg",
        Money.of("2000"),
        version(delivery));
    assertThat(entries.deliveries(propertyId, 2025)).isEmpty();
    assertThat(entries.deliveries(propertyId, 2028)).hasSize(1);
    assertThat(events.stream(CostDataChangedEvent.class).map(CostDataChangedEvent::year))
        .as("from the former to the new year")
        .containsExactly(2025, 2026, 2027, 2028);
  }

  @Test
  @DisplayName("F-33: a delivery and a reading entered by mistake can be deleted")
  void deleteEntries() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = entries.deliveries(propertyId, 2025).getFirst();
    FuelStockReadingDetails closing = entries.stockReadings(propertyId, 2025).getLast();
    events.clear();

    entries.deleteStockReading(propertyId, closing.id(), closing.version());
    assertThat(events.stream(CostDataChangedEvent.class).map(CostDataChangedEvent::year))
        .as("the closing stock was also the opening stock of 2026")
        .containsExactly(2025, 2026);
    entries.deleteDelivery(propertyId, delivery.id(), delivery.version());

    assertThat(entries.deliveries(propertyId, 2025)).isEmpty();
    assertThat(entries.stockReadings(propertyId, 2025)).hasSize(1);
    assertThatThrownBy(() -> entries.deleteDelivery(propertyId, delivery.id(), delivery.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht gefunden");
  }

  @Test
  @DisplayName(
      "F-33: a corrected reading replaces all values; a second one for the day is rejected")
  void updateStockReading() {
    recordReferenceYear();
    FuelStockReadingDetails opening = entries.stockReadings(propertyId, 2025).getFirst();

    entries.updateStockReading(
        propertyId, opening.id(), bd("9000"), null, null, Money.of("2800"), opening.version());

    assertThat(entries.stockReadings(propertyId, 2025).getFirst())
        .satisfies(r -> {
          assertThat(r.quantity()).isEqualByComparingTo("9000");
          assertThat(r.capacity()).isNull();
          assertThat(r.determinationMethod()).isNull();
          assertThat(r.value()).isEqualTo(Money.of("2800"));
        });
    assertThatThrownBy(
            () -> entries.addStockReading(propertyId, d("2024-12-31"), bd("1"), null, null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("schon eine Ablesung");
    FuelStockReadingDetails closing = entries.stockReadings(propertyId, 2025).getLast();
    assertThatThrownBy(() ->
            entries.updateStockReading(
                propertyId, closing.id(), bd("17801"), null, null, null, closing.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("negativer Verbrauch");
    assertThatThrownBy(() ->
            entries.updateStockReading(
                propertyId, closing.id(), bd("1"), null, null, Money.of("1"), closing.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("ersten Anfangsbestand");
  }

  @Test
  @DisplayName("F-85: a stale version of a delivery or reading is rejected")
  void staleVersions() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = entries.deliveries(propertyId, 2025).getFirst();
    FuelStockReadingDetails reading = entries.stockReadings(propertyId, 2025).getFirst();
    long stale = delivery.version() + 1;

    assertThatThrownBy(() ->
            entries.updateDelivery(
                propertyId, delivery.id(), d("2025-03-10"), null, bd("1"), "kg", Money.ZERO, stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> entries.deleteDelivery(propertyId, delivery.id(), stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() ->
            entries.updateStockReading(
                propertyId, reading.id(), bd("1"), null, null, null, reading.version() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(
            () -> entries.deleteStockReading(propertyId, reading.id(), reading.version() + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("F-33, R-08: quantities in different units are not added up")
  void differentUnits() {
    recordReferenceYear();
    long id = entries.addDelivery(propertyId, d("2025-11-01"), null, bd("5"), "t", Money.of("9"));

    assertThatThrownBy(() -> fuel.fuelCosts(propertyId, 2025))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("verschiedene Einheiten (kg, t)");
    entries.updateDelivery(
        propertyId, id, d("2025-11-01"), null, bd("5000"), "KG", Money.of("9"), 0);
    assertThat(fuel.fuelCosts(propertyId, 2025).orElseThrow().deliveredQuantity())
        .as("upper and lower case don't matter")
        .isEqualByComparingTo("13800");
    assertThat(entries.unit(propertyId, 2025))
        .hasValueSatisfying(u -> assertThat(u).isEqualToIgnoringCase("kg"));
  }

  @Test
  @DisplayName("F-33, R-08: another unit than the opening stock's is only possible from empty")
  void unitOfTheOpeningStock() {
    recordReferenceYear();
    fuel.recordDelivery(propertyId, d("2026-02-01"), null, bd("500"), "l", Money.of("400"));
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, d("2026-12-31"), bd("1"), null, null, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("verschiedene Einheiten (kg, l)");

    fuel.recordStockReading(propertyId, d("2025-12-31"), bd("0"), null, null, null);
    fuel.recordStockReading(propertyId, d("2026-12-31"), bd("100"), null, null, null);
    assertThat(fuel.fuelCosts(propertyId, 2026).orElseThrow().consumption())
        .isEqualByComparingTo("400");
  }

  @Test
  @DisplayName("F-33: an entry of another property can't be changed or deleted")
  void entriesOfAnotherProperty() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = entries.deliveries(propertyId, 2025).getFirst();
    FuelStockReadingDetails reading = entries.stockReadings(propertyId, 2025).getLast();
    long other = propertyId + 1;

    assertThatThrownBy(() ->
            entries.updateDelivery(
                other,
                delivery.id(),
                d("2025-03-10"),
                null,
                bd("1"),
                "kg",
                Money.ZERO,
                delivery.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Lieferung wurde nicht gefunden.");
    assertThatThrownBy(() -> entries.deleteDelivery(other, delivery.id(), delivery.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Lieferung wurde nicht gefunden.");
    assertThatThrownBy(() ->
            entries.updateStockReading(
                other, reading.id(), bd("1"), null, null, null, reading.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Ablesung wurde nicht gefunden.");
    assertThatThrownBy(() -> entries.deleteStockReading(other, reading.id(), reading.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Ablesung wurde nicht gefunden.");

    assertThat(entries.deliveries(propertyId, 2025)).containsExactly(delivery);
    assertThat(entries.stockReadings(propertyId, 2025)).contains(reading);
  }

  @Test
  @DisplayName("BR-08: no correction or deletion if a later year is released")
  void correctionsAreLocked() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = entries.deliveries(propertyId, 2025).getFirst();
    FuelStockReadingDetails reading = entries.stockReadings(propertyId, 2025).getLast();
    Mockito.doReturn(true).when(lock).isLocked(eq(propertyId), argThat(DateRange::isOpen));

    assertThatThrownBy(() ->
            entries.updateDelivery(
                propertyId,
                delivery.id(),
                d("2025-03-10"),
                null,
                bd("1"),
                "kg",
                Money.ZERO,
                delivery.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> entries.deleteDelivery(propertyId, delivery.id(), delivery.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() ->
            entries.updateStockReading(
                propertyId, reading.id(), bd("1"), null, null, null, reading.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(
            () -> entries.deleteStockReading(propertyId, reading.id(), reading.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @DisplayName("BR-08: a delivery can't be moved out of or into a released year")
  void movingIsLockedFromTheEarlierDay() {
    long id = fuel.recordDelivery(propertyId, d("2025-03-10"), null, bd("1"), "kg", Money.ZERO);
    long open = fuel.recordDelivery(propertyId, d("2026-03-10"), null, bd("1"), "kg", Money.ZERO);
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(d("2025-12-31"))));

    assertThatThrownBy(() ->
            entries.updateDelivery(
                propertyId, id, d("2026-01-02"), null, bd("1"), "kg", Money.ZERO, 0))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() ->
            entries.updateDelivery(
                propertyId, open, d("2025-12-30"), null, bd("1"), "kg", Money.ZERO, 0))
        .isInstanceOf(SettlementPeriodLockedException.class);
    entries.updateDelivery(propertyId, open, d("2026-01-02"), null, bd("2"), "kg", Money.ZERO, 0);
  }

  @Test
  @DisplayName("F-33, BR-11: values the database can't hold get a German message")
  void limits() {
    LocalDate day = d("2025-01-10");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, d("0025-01-10"), null, bd("1"), "kg", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("2000 bis 2100");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, day, null, bd("100000000000"), "kg", Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zu groß");
    assertThatThrownBy(() ->
            fuel.recordDelivery(propertyId, day, null, bd("1"), "kg", Money.of("1000000000000")))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zu groß");
    assertThatThrownBy(
            () -> fuel.recordDelivery(propertyId, day, null, bd("1"), "x".repeat(21), Money.ZERO))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("höchstens 20 Zeichen");
    assertThatThrownBy(
            () -> fuel.recordStockReading(propertyId, day, bd("1"), null, "x".repeat(31), null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("höchstens 30 Zeichen");
  }

  private long version(FuelDeliveryDetails delivery) {
    return jdbc.queryForObject(
        "SELECT version FROM fuel_delivery WHERE id = ?", Long.class, delivery.id());
  }
}
