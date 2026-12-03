package de.immomaster.lease;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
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
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link ConditionChangeService} and the condition history on {@code lease/condition-change.sql}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/condition-change.sql")
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class ConditionChangeServiceIntegrationTests {

  private static final long PROPERTY = 8401;
  private static final long MIETER12 = 8431;
  private static final long WITH_LATER_PERIOD = 8432;
  private static final long DRAFT = 8433;
  private static final long GARAGE_LEASE_UNIT = 8452;
  private static final LocalDate NOV_2025 = LocalDate.of(2025, 11, 1);

  @Autowired ConditionChangeService changes;
  @Autowired LeaseService leases;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;
  @PersistenceContext EntityManager em;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  /** Each call runs in its own transaction in the app; start the next one with a fresh context. */
  private void nextCall() {
    em.flush();
    em.clear();
  }

  private long version(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  /** Mieter12's current values with another base rent. */
  private static ConditionChangeData mieter12(
      LocalDate validFrom, ConditionChangeReason reason, String baseRent, int householdSize) {
    return new ConditionChangeData(
        validFrom,
        reason,
        Money.of(baseRent),
        Map.of(GARAGE_LEASE_UNIT, Money.of("40")),
        Map.of(
            RentComponentType.PREPAYMENT_OPERATING, Money.of("150"),
            RentComponentType.PREPAYMENT_HEATING, Money.of("90")),
        householdSize);
  }

  private LeaseSaveResult change(long leaseId, ConditionChangeData data) {
    LeaseSaveResult result = changes.changeConditions(leaseId, version(leaseId), data);
    // The overlap constraint (BR-04) is deferred to the commit, which the rollback never reaches.
    jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
    nextCall();
    return result;
  }

  @Test
  @DisplayName("T-17: base rent 385 € from 01.11.2025 gives 4,370 € base rent for 2025")
  void t17BaseRentForTheYear() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));

    BigDecimal baseRent2025 = BigDecimal.ZERO;
    for (int month = 1; month <= 12; month++) {
      for (MonthlyRentComponent c : leases.rentComponentsFor(MIETER12, YearMonth.of(2025, month))) {
        if (c.type() == RentComponentType.BASE_RENT) {
          baseRent2025 = baseRent2025.add(c.monthlyAmount().amount());
        }
      }
    }
    assertThat(baseRent2025).isEqualByComparingTo("4370");
  }

  @Test
  @DisplayName("F-11, BR-04: the old period ends the day before and is kept; no gap, no overlap")
  void newPeriodEndsTheOldOne() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));

    List<ConditionPeriodDetails> history = leases.conditionHistory(MIETER12);
    assertThat(history)
        .extracting(ConditionPeriodDetails::valid, ConditionPeriodDetails::changeReason)
        .containsExactly(
            tuple(DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 10, 31)), null),
            tuple(DateRange.from(NOV_2025), ConditionChangeReason.RENT_INCREASE));
    assertThat(history.get(0).baseRent()).isEqualTo(Money.of("360"));
    assertThat(history.get(1).baseRent()).isEqualTo(Money.of("385"));
    assertThat(history.get(1).additionalRents()).containsEntry(GARAGE_LEASE_UNIT, Money.of("40"));
  }

  @Test
  @DisplayName("F-11: derived values total prepayment, gross rent and base rent per m²")
  void derivedValues() {
    ConditionPeriodDetails first = leases.conditionHistory(MIETER12).getFirst();

    assertThat(first.totalPrepayment()).isEqualTo(Money.of("240"));
    assertThat(first.grossRent()).isEqualTo(Money.of("640")); // 360 + 40 + 150 + 90 (T-18)
    assertThat(first.baseRentPerSquareMeter()).isEqualByComparingTo("6.00"); // 360 / 60 m²
    assertThat(first.householdSize()).isEqualTo(2);
  }

  @Test
  @DisplayName("BR-04: a change before a later period ends at that period; the later one is kept")
  void changeBeforeLaterPeriodKeepsIt() {
    ConditionChangeData data =
        new ConditionChangeData(
            LocalDate.of(2025, 4, 1),
            ConditionChangeReason.PREPAYMENT_ADJUSTMENT,
            Money.of("500"),
            Map.of(),
            Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("120")),
            1);
    change(WITH_LATER_PERIOD, data);

    assertThat(leases.conditionHistory(WITH_LATER_PERIOD))
        .extracting(ConditionPeriodDetails::valid, ConditionPeriodDetails::totalPrepayment)
        .containsExactly(
            tuple(
                DateRange.of(LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 31)), Money.of("100")),
            tuple(
                DateRange.of(LocalDate.of(2025, 4, 1), LocalDate.of(2025, 6, 30)), Money.of("120")),
            tuple(DateRange.from(LocalDate.of(2025, 7, 1)), Money.of("100")));
  }

  @Test
  @DisplayName("F-11: a change on the day a period starts corrects that period")
  void changeOnStartDayCorrects() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.HOUSEHOLD_SIZE, "390", 3));

    List<ConditionPeriodDetails> history = leases.conditionHistory(MIETER12);
    assertThat(history).hasSize(2);
    assertThat(history.get(1).baseRent()).isEqualTo(Money.of("390"));
    assertThat(history.get(1).householdSize()).isEqualTo(3);
    assertThat(history.get(1).changeReason()).isEqualTo(ConditionChangeReason.HOUSEHOLD_SIZE);
  }

  @Test
  @DisplayName("F-11: correcting the first period keeps it the lease's first period")
  void correctFirstPeriod() {
    change(MIETER12, mieter12(LocalDate.of(2025, 1, 1), ConditionChangeReason.OTHER, "365", 2));

    List<ConditionPeriodDetails> history = leases.conditionHistory(MIETER12);
    assertThat(history).hasSize(1);
    assertThat(history.getFirst().baseRent()).isEqualTo(Money.of("365"));
    assertThat(history.getFirst().changeReason()).isNull();
  }

  @Test
  @DisplayName("UC-05: the reason of the change is stored")
  void reasonsAreStored() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.ADDITIONAL_OBJECT, "385", 2));

    assertThat(
            jdbc.queryForObject(
                "SELECT change_reason FROM condition_period WHERE lease_id = ? AND valid_from = ?",
                String.class,
                MIETER12,
                NOV_2025))
        .isEqualTo("ADDITIONAL_OBJECT");
  }

  @Test
  @DisplayName("F-11: publishes LeaseChangedEvent from the day of the change")
  void publishesEvent() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));

    assertThat(events.stream(LeaseChangedEvent.class))
        .containsExactly(new LeaseChangedEvent(MIETER12, PROPERTY, NOV_2025));
  }

  @Test
  @DisplayName("T-25, F-85: the second of two concurrent changes is rejected")
  void t25ConcurrentChangeRejected() {
    long loaded = version(MIETER12);
    LeaseSaveResult first =
        changes.changeConditions(
            MIETER12, loaded, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));
    nextCall();
    assertThat(first.version()).isEqualTo(version(MIETER12)).isGreaterThan(loaded);

    assertThatThrownBy(() ->
            changes.changeConditions(
                MIETER12,
                loaded,
                mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "400", 2)))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("BR-08: no change with effect in a released settlement period")
  void releasedPeriodRejected() {
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);

    assertThatThrownBy(() ->
            change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2)))
        .isInstanceOf(SettlementPeriodLockedException.class);
    verify(lock).isLocked(PROPERTY, DateRange.from(NOV_2025));
    assertThat(leases.conditionHistory(MIETER12)).hasSize(1);
  }

  @Test
  @DisplayName(
      "BR-08: checks the days from the change on; an earlier released period is no obstacle")
  void backdatedChangeAfterReleasedPeriodAllowed() {
    // Everything up to 31.10.2025 is released.
    when(lock.isLocked(
            eq(PROPERTY), argThat((DateRange r) -> r.end() != null && r.end().isBefore(NOV_2025))))
        .thenReturn(true);

    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));

    verify(lock).isLocked(PROPERTY, DateRange.from(NOV_2025));
    assertThat(leases.conditionHistory(MIETER12)).hasSize(2);
  }

  @Test
  @DisplayName("BR-04: a change in the middle of a month splits that month")
  void midMonthChange() {
    LocalDate nov15 = LocalDate.of(2025, 11, 15);
    change(MIETER12, mieter12(nov15, ConditionChangeReason.RENT_INCREASE, "385", 2));

    assertThat(leases.rentComponentsFor(MIETER12, YearMonth.of(2025, 11)))
        .filteredOn(c -> c.type() == RentComponentType.BASE_RENT)
        .extracting(c -> c.monthlyAmount(), MonthlyRentComponent::validWithinMonth)
        .containsExactly(
            tuple(Money.of("360"), DateRange.of(NOV_2025, LocalDate.of(2025, 11, 14))),
            tuple(Money.of("385"), DateRange.of(nov15, LocalDate.of(2025, 11, 30))));
  }

  @Test
  @DisplayName("BR-09: more than two decimal places are rejected")
  void tooManyDecimalsRejected() {
    assertThatThrownBy(() ->
            change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385.001", 2)))
        .isInstanceOf(BusinessException.class);
  }

  @Test
  @DisplayName("BR-09: negative prepayments and additional rents are rejected")
  void negativePrepaymentAndAdditionalRentRejected() {
    ConditionChangeData negativePrepayment =
        new ConditionChangeData(
            NOV_2025,
            ConditionChangeReason.PREPAYMENT_ADJUSTMENT,
            Money.of("360"),
            Map.of(GARAGE_LEASE_UNIT, Money.of("40")),
            Map.of(RentComponentType.PREPAYMENT_OPERATING, Money.of("-10")),
            2);
    ConditionChangeData negativeAdditional =
        new ConditionChangeData(
            NOV_2025,
            ConditionChangeReason.OTHER,
            Money.of("360"),
            Map.of(GARAGE_LEASE_UNIT, Money.of("-40")),
            Map.of(),
            2);
    assertThatThrownBy(() -> change(MIETER12, negativePrepayment))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Vorauszahlung");
    assertThatThrownBy(() -> change(MIETER12, negativeAdditional))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Zusatzmiete");
  }

  @Test
  @DisplayName("BR-09: a negative household size is rejected")
  void negativeHouseholdRejected() {
    assertThatThrownBy(() ->
            change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.HOUSEHOLD_SIZE, "360", -1)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Personen");
  }

  @Test
  @DisplayName("F-11: no additional rent for a lease unit that ended before the new period")
  void endedLeaseUnitRejected() {
    ConditionChangeData data =
        new ConditionChangeData(
            NOV_2025,
            ConditionChangeReason.OTHER,
            Money.of("360"),
            Map.of(GARAGE_LEASE_UNIT, Money.of("40"), 8455L, Money.of("25")),
            Map.of(
                RentComponentType.PREPAYMENT_OPERATING, Money.of("150"),
                RentComponentType.PREPAYMENT_HEATING, Money.of("90")),
            2);
    assertThatThrownBy(() -> change(MIETER12, data))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht mehr zum Vertrag");
  }

  @Test
  @DisplayName("BR-09: negative amounts are rejected")
  void negativeAmountRejected() {
    assertThatThrownBy(() ->
            change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "-1", 2)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Kaltmiete");
  }

  @Test
  @DisplayName("BR-09: household size 0 is saved with a hint for a residential lease")
  void householdZeroWarns() {
    LeaseSaveResult result =
        change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.HOUSEHOLD_SIZE, "360", 0));

    assertThat(result.warnings()).singleElement().asString().contains("0 Personen");
  }

  @Test
  @DisplayName("F-11: the date must lie within the lease term")
  void dateBeforeStartRejected() {
    assertThatThrownBy(() ->
            change(
                MIETER12,
                mieter12(LocalDate.of(2024, 12, 1), ConditionChangeReason.OTHER, "385", 2)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Vertragslaufzeit");
  }

  @Test
  @DisplayName("F-11: unchanged values are not saved")
  void unchangedRejected() {
    assertThatThrownBy(
            () -> change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.OTHER, "360.00", 2)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("unverändert");
  }

  @Test
  @DisplayName("F-11: additional rent only for the lease's own units")
  void foreignLeaseUnitRejected() {
    ConditionChangeData data =
        new ConditionChangeData(
            NOV_2025,
            ConditionChangeReason.OTHER,
            Money.of("360"),
            Map.of(8453L, Money.of("10")),
            Map.of(),
            2);
    assertThatThrownBy(() -> change(MIETER12, data))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("nicht zu diesem Vertrag");
  }

  @Test
  @DisplayName("F-11: a draft is changed in the wizard, not here")
  void draftRejected() {
    assertThatThrownBy(() ->
            change(
                DRAFT,
                new ConditionChangeData(
                    NOV_2025, ConditionChangeReason.OTHER, Money.of("420"), Map.of(), Map.of(), 1)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Entwurf");
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("F-11: management may not change conditions")
  void managementDenied() {
    assertThatThrownBy(() ->
            change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2)))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName("F-11: admin may change conditions")
  void adminAllowed() {
    change(MIETER12, mieter12(NOV_2025, ConditionChangeReason.RENT_INCREASE, "385", 2));

    assertThat(leases.conditionHistory(MIETER12)).hasSize(2);
  }
}
