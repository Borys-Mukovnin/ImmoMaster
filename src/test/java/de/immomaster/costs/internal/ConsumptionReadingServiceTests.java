package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.ConsumptionReadingData;
import de.immomaster.costs.ConsumptionReadingService;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.ConsumptionSlot;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.costs.CostService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumption values (F-36) on {@code costs/consumption-readings.sql}; each test is rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/costs/consumption-readings.sql")
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class ConsumptionReadingServiceTests {

  private static final long PROPERTY = 8801;
  private static final long W_1 = 8811;
  private static final long W_2 = 8812;
  private static final long W_3 = 8813;
  private static final long W_4 = 8814;
  private static final long X_1 = 8815;
  private static final long LU_1 = 8851;
  private static final long LU_2 = 8852;
  private static final long LU_OLD = 8854;
  private static final long LU_3 = 8855;
  private static final long LU_X = 8856;
  private static final String WVZ = "WVZ";

  @Autowired ConsumptionReadingService service;
  @Autowired CostService costs;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
  }

  private static ConsumptionReadingData value(long unit, Long leaseUnit, String value) {
    return new ConsumptionReadingData(
        unit, leaseUnit, value == null ? null : new BigDecimal(value));
  }

  private List<ConsumptionReadingSummary> stored() {
    em.flush();
    return costs.consumptionReadings(PROPERTY, 2025);
  }

  @Test
  @DisplayName("F-36: users of the year are the lease units in use and the units with vacancy")
  void slots() {
    assertThat(service.slots(PROPERTY, 2025, WVZ))
        .extracting(
            ConsumptionSlot::rentalUnitCode, ConsumptionSlot::leaseNumber, ConsumptionSlot::period)
        .containsExactly(
            tuple("W_1", "V-CR-1", DateRange.ofYear(2025)),
            tuple(
                "W_2", "V-CR-2", DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30))),
            tuple("W_2", null, DateRange.of(LocalDate.of(2025, 7, 1), LocalDate.of(2025, 12, 31))),
            tuple("W_3", null, DateRange.ofYear(2025)),
            tuple("W_4", "V-CR-3", DateRange.ofYear(2025)));
    assertThat(service.slots(-1, 2025, WVZ)).isEmpty();
  }

  @Test
  @DisplayName("F-36: bulk save stores one value per user and shows it in the slots")
  void bulkSave() {
    service.saveReadings(
        PROPERTY,
        2025,
        WVZ,
        List.of(
            value(W_1, LU_1, "812.5"),
            value(W_2, LU_2, "300"),
            value(W_2, null, "12"),
            value(W_3, null, "0"),
            value(W_4, LU_3, "640")));

    assertThat(stored())
        .extracting(
            ConsumptionReadingSummary::rentalUnitId,
            ConsumptionReadingSummary::leaseUnitId,
            r -> r.value().stripTrailingZeros().toPlainString(),
            ConsumptionReadingSummary::allocationKeyCode)
        .containsExactlyInAnyOrder(
            tuple(W_1, LU_1, "812.5", WVZ),
            tuple(W_2, LU_2, "300", WVZ),
            tuple(W_2, null, "12", WVZ),
            tuple(W_3, null, "0", WVZ),
            tuple(W_4, LU_3, "640", WVZ));
    assertThat(service.slots(PROPERTY, 2025, WVZ).getFirst().value()).isEqualByComparingTo("812.5");
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(PROPERTY, 2025));
  }

  @Test
  @DisplayName("F-36: saving again replaces the value, null removes it, others stay")
  void replaceAndRemove() {
    service.saveReadings(
        PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "100"), value(W_3, null, "5")));
    service.saveReadings(
        PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "120"), value(W_4, LU_3, null)));
    service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_3, null, null)));

    assertThat(stored())
        .extracting(ConsumptionReadingSummary::rentalUnitId, r -> r.value().intValue())
        .containsExactly(tuple(W_1, 120));
    assertThat(events.stream(CostDataChangedEvent.class)).hasSize(3);
  }

  @Test
  @DisplayName("F-36: an unchanged submit publishes no event")
  void unchanged() {
    service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "100")));
    service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "100.00")));
    service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_4, LU_3, null)));
    assertThat(events.stream(CostDataChangedEvent.class)).hasSize(1);
  }

  @Test
  @DisplayName("F-36: only lease units of the property in use in the year can be chosen")
  void onlyActiveLeaseUnits() {
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_4, LU_OLD, "1"))))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht aktiv");
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(X_1, LU_X, "1"))))
        .hasMessageContaining("nicht aktiv");
    // a lease unit given with another rental unit
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_2, LU_1, "1"))))
        .hasMessageContaining("nicht aktiv");
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, null, "1"))))
        .hasMessageContaining("stand im Jahr 2025 nicht leer");
    assertThat(stored()).isEmpty();
  }

  @Test
  @DisplayName("F-36: values are ≥ 0 with at most 10 decimal places; a user only once")
  void valueRules() {
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "-0.1"))))
        .hasMessage(
            "Der Verbrauchswert für die Einheit W_1 (Vertrag V-CR-1) darf nicht negativ sein.");
    assertThatThrownBy(() ->
            service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "1.00000000001"))))
        .hasMessageContaining("zu viele Stellen");
    assertThatThrownBy(() ->
            service.saveReadings(
                PROPERTY, 2025, WVZ, List.of(value(W_3, null, "1"), value(W_3, null, "2"))))
        .hasMessageContaining("Leerstand der Einheit W_3 ist der Verbrauchswert doppelt");
    assertThat(stored()).isEmpty();
  }

  @Test
  @DisplayName("F-36: only consumption-based keys, existing properties and plausible years")
  void keyPropertyYear() {
    List<ConsumptionReadingData> one = List.of(value(W_1, LU_1, "1"));
    assertThatThrownBy(() -> service.saveReadings(PROPERTY, 2025, "NHN", one))
        .hasMessageContaining("nur für Umlageschlüssel nach Verbrauch");
    assertThatThrownBy(() -> service.slots(PROPERTY, 2025, "XYZ"))
        .hasMessageContaining("Umlageschlüssel wurde nicht gefunden");
    assertThatThrownBy(() -> service.saveReadings(-1, 2025, WVZ, one))
        .hasMessageContaining("Liegenschaft wurde nicht gefunden");
    assertThatThrownBy(() -> service.saveReadings(PROPERTY, 1999, WVZ, one))
        .hasMessageContaining("zwischen 2000 und 2100");
  }

  @Test
  @DisplayName("F-36, F-46: a released settlement year rejects consumption values")
  void lockedYear() {
    Mockito.doReturn(true).when(lock).isLocked(eq(PROPERTY), eq(DateRange.ofYear(2025)));
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "1"))))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThat(stored()).isEmpty();
    assertThat(events.stream(CostDataChangedEvent.class)).isEmpty();
  }

  private void sql(String statement) {
    em.flush();
    em.createNativeQuery(statement).executeUpdate();
    em.clear();
  }

  @Test
  @DisplayName("F-36, E-10: vacancy only within rentable from/until, also for partial shares")
  void vacancyWithinAvailability() {
    sql("UPDATE rental_unit SET rentable_until = '2025-09-30' WHERE id = 8812");
    sql("UPDATE rental_unit SET rentable_from = '2025-04-01' WHERE id = 8813");
    sql("UPDATE rental_unit SET rentable_until = '2024-12-31' WHERE id = 8815");
    sql("UPDATE lease_unit SET share = 0.5 WHERE id = 8851");

    assertThat(service.slots(PROPERTY, 2025, WVZ))
        .extracting(
            ConsumptionSlot::rentalUnitCode, ConsumptionSlot::leaseNumber, ConsumptionSlot::period)
        .containsExactly(
            tuple("W_1", "V-CR-1", DateRange.ofYear(2025)),
            tuple("W_1", null, DateRange.ofYear(2025)),
            tuple(
                "W_2", "V-CR-2", DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 6, 30))),
            tuple("W_2", null, DateRange.of(LocalDate.of(2025, 7, 1), LocalDate.of(2025, 9, 30))),
            tuple("W_3", null, DateRange.of(LocalDate.of(2025, 4, 1), LocalDate.of(2025, 12, 31))),
            tuple("W_4", "V-CR-3", DateRange.ofYear(2025)));
    // a unit that could not be rented in the year has no vacancy
    sql(
        "UPDATE rental_unit SET rentable_from = NULL, rentable_until = '2024-12-31' WHERE id = 8813");
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_3, null, "1"))))
        .hasMessageContaining("stand im Jahr 2025 nicht leer");
  }

  @Test
  @DisplayName("F-36: a value without a user any more is shown as outdated and can only be removed")
  void outdatedValue() {
    service.saveReadings(
        PROPERTY, 2025, WVZ, List.of(value(W_2, null, "12"), value(W_1, LU_1, "100")));
    // W_2 can no longer be rented after its lease ended, so its vacancy disappears
    sql("UPDATE rental_unit SET rentable_until = '2025-06-30' WHERE id = 8812");

    List<ConsumptionSlot> slots = service.slots(PROPERTY, 2025, WVZ);
    assertThat(slots).hasSize(5);
    assertThat(slots.getLast())
        .extracting(
            ConsumptionSlot::rentalUnitCode,
            ConsumptionSlot::leaseUnitId,
            s -> s.value().intValue(),
            ConsumptionSlot::outdated)
        .containsExactly("W_2", null, 12, true);
    assertThat(slots.subList(0, 4)).noneMatch(ConsumptionSlot::outdated);

    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_2, null, "13"))))
        .hasMessage(
            "Für den Leerstand der Einheit W_2 gibt es im Jahr 2025 keinen Nutzer mehr; der Wert"
                + " kann nur noch entfernt werden.");

    service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_2, null, null)));
    assertThat(stored()).extracting(ConsumptionReadingSummary::rentalUnitId).containsExactly(W_1);
    assertThat(service.slots(PROPERTY, 2025, WVZ)).hasSize(4).noneMatch(ConsumptionSlot::outdated);
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-36: management can read the values but not save them")
  void managementReadOnly() {
    assertThat(service.slots(PROPERTY, 2025, WVZ)).hasSize(5);
    assertThatThrownBy(
            () -> service.saveReadings(PROPERTY, 2025, WVZ, List.of(value(W_1, LU_1, "1"))))
        .isInstanceOf(AccessDeniedException.class);
  }
}
