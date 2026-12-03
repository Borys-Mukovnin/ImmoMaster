package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
  @DisplayName("F-33: deliveries and the stock readings of a year are listed for the page")
  void listsDeliveriesAndReadings() {
    recordReferenceYear();
    fuel.recordStockReading(propertyId, d("2026-12-31"), bd("5000"), null, null, null);

    assertThat(fuel.deliveries(propertyId, 2025))
        .singleElement()
        .satisfies(delivery -> {
          assertThat(delivery.deliveryDate()).isEqualTo(d("2025-03-10"));
          assertThat(delivery.supplier()).isEqualTo("Pellets GmbH");
          assertThat(delivery.quantity()).isEqualByComparingTo("8800");
          assertThat(delivery.amount()).isEqualTo(Money.of("2587.20"));
        });
    assertThat(fuel.deliveries(propertyId, 2026)).isEmpty();
    assertThat(fuel.stockReadings(propertyId, 2025))
        .extracting(FuelStockReadingDetails::readingDate)
        .containsExactly(d("2024-12-31"), d("2025-12-31"));
    assertThat(fuel.stockReadings(propertyId, 2025).getFirst().stockValue())
        .isEqualTo(Money.of("2862.23"));
  }

  @Test
  @DisplayName("F-33/F-85: a delivery is changed with its version and the costs follow")
  void updateDelivery() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();

    fuel.updateDelivery(
        propertyId,
        delivery.id(),
        d("2025-03-11"),
        null,
        bd("8800"),
        "kg",
        Money.of("2687.20"),
        delivery.version());

    FuelDeliveryDetails changed = fuel.deliveries(propertyId, 2025).getFirst();
    assertThat(changed.deliveryDate()).isEqualTo(d("2025-03-11"));
    assertThat(changed.supplier()).isNull();
    assertThat(fuel.fuelCosts(propertyId, 2025).orElseThrow().deliveredAmount())
        .isEqualTo(Money.of("2687.20"));
    assertThatThrownBy(() ->
            fuel.updateDelivery(
                propertyId,
                delivery.id(),
                d("2025-03-11"),
                null,
                bd("1"),
                "kg",
                Money.ZERO,
                delivery.version() - 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() ->
            fuel.updateDelivery(
                propertyId,
                delivery.id(),
                d("2025-03-11"),
                null,
                bd("0"),
                "kg",
                Money.ZERO,
                fuel.deliveries(propertyId, 2025).getFirst().version()))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("F-33: a delivery is deleted and the change is announced")
  void deleteDelivery() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();

    fuel.deleteDelivery(propertyId, delivery.id(), delivery.version());

    assertThat(fuel.deliveries(propertyId, 2025)).isEmpty();
    assertThat(events.stream(CostDataChangedEvent.class))
        .contains(new CostDataChangedEvent(propertyId, 2025));
    assertThatThrownBy(() -> fuel.deleteDelivery(propertyId, delivery.id(), delivery.version()))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Lieferung wurde nicht gefunden.");
  }

  @Test
  @DisplayName("BR-08: changing or deleting a delivery in a released year is refused")
  void lockedDeliveryChange() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(d("2025-06-01"))));

    assertThatThrownBy(() ->
            fuel.updateDelivery(
                propertyId,
                delivery.id(),
                d("2026-03-11"),
                null,
                bd("1"),
                "kg",
                Money.ZERO,
                delivery.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThatThrownBy(() -> fuel.deleteDelivery(propertyId, delivery.id(), delivery.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }

  @Test
  @DisplayName("F-33: a delivery of another property cannot be changed or deleted")
  void otherPropertysDelivery() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();
    long other =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Andere', 'Teststraße', '2', '12345', 'Teststadt') RETURNING id",
            Long.class);

    assertThatThrownBy(() ->
            fuel.updateDelivery(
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
    assertThatThrownBy(() -> fuel.deleteDelivery(other, delivery.id(), delivery.version()))
        .isInstanceOf(BusinessException.class);
    assertThat(fuel.deliveries(propertyId, 2025)).hasSize(1);
  }

  @Test
  @DisplayName("BR-08: a delivery cannot be moved into a released year")
  void moveIntoLockedYear() {
    recordReferenceYear();
    FuelDeliveryDetails delivery = fuel.deliveries(propertyId, 2025).getFirst();
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(d("2024-06-01"))));

    assertThatThrownBy(() ->
            fuel.updateDelivery(
                propertyId,
                delivery.id(),
                d("2024-06-01"),
                null,
                bd("1"),
                "kg",
                Money.ZERO,
                delivery.version()))
        .isInstanceOf(SettlementPeriodLockedException.class);
  }
}
