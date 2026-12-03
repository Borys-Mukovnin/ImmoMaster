package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.Co2CostDetails;
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.CostDataChangedEvent;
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

/** Recording CO2 costs (F-35) against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class Co2CostServiceTests {

  @Autowired Co2CostService co2;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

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

  @Test
  @DisplayName("F-35: CO2 costs are recorded once per property and year and announced")
  void record() {
    long id = co2.record(propertyId, 2025, Money.of("1000.00"), new BigDecimal("950.5"), null);

    Co2CostDetails details = co2.find(propertyId, 2025).orElseThrow();
    assertThat(details.id()).isEqualTo(id);
    assertThat(details.amount()).isEqualTo(Money.of("1000.00"));
    assertThat(details.emissionsKg()).isEqualByComparingTo("950.5");
    assertThat(co2.find(propertyId, 2024)).isEmpty();
    assertThat(events.stream(CostDataChangedEvent.class))
        .containsExactly(new CostDataChangedEvent(propertyId, 2025));
  }

  @Test
  @DisplayName("F-35/F-85: recording again replaces the values with the version read before")
  void replace() {
    long id = co2.record(propertyId, 2025, Money.of("1000.00"), new BigDecimal("950"), null);
    long version = co2.find(propertyId, 2025).orElseThrow().version();

    long replaced = co2.record(propertyId, 2025, Money.of("1200.00"), BigDecimal.TEN, version);

    assertThat(replaced).isEqualTo(id);
    assertThat(co2.find(propertyId, 2025).orElseThrow().amount()).isEqualTo(Money.of("1200.00"));
    assertThat(events.stream(CostDataChangedEvent.class)).hasSize(2);
  }

  @Test
  @DisplayName("F-85: a second record without or with an old version is refused")
  void concurrentChange() {
    co2.record(propertyId, 2025, Money.of("1000.00"), new BigDecimal("950"), null);
    long version = co2.find(propertyId, 2025).orElseThrow().version();

    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.ZERO, BigDecimal.ZERO, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("bereits CO2-Kosten erfasst");
    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.ZERO, BigDecimal.ZERO, version + 1))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("BR-09: negative amounts or emissions and too many decimals are refused")
  void invalidValues() {
    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.of("-1"), BigDecimal.ONE, null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die CO2-Kosten dürfen nicht negativ sein.");
    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.of("1.001"), BigDecimal.ONE, null))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(
            () -> co2.record(propertyId, 2025, Money.ZERO, new BigDecimal("-0.001"), null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der CO2-Ausstoß darf nicht negativ sein.");
    assertThatThrownBy(
            () -> co2.record(propertyId, 2025, Money.ZERO, new BigDecimal("1.0001"), null))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> co2.record(propertyId, 1999, Money.ZERO, BigDecimal.ZERO, null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Das Abrechnungsjahr muss zwischen 2000 und 2100 liegen.");
    assertThatThrownBy(
            () -> co2.record(propertyId, 2025, Money.ZERO, new BigDecimal("100000000000"), null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der CO2-Ausstoß ist zu hoch.");
    assertThatThrownBy(
            () -> co2.record(propertyId, 2025, Money.of("1000000000000"), BigDecimal.ZERO, null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die CO2-Kosten sind zu hoch.");
    assertThatThrownBy(() -> co2.record(-1, 2025, Money.ZERO, BigDecimal.ZERO, null))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Liegenschaft wurde nicht gefunden.");
    assertThat(co2.find(propertyId, 2025)).isEmpty();
  }

  @Test
  @DisplayName("BR-08: CO2 costs of a year in a released settlement period are locked")
  void locked() {
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(2025, 6, 1))));

    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.ZERO, BigDecimal.ZERO, null))
        .isInstanceOf(SettlementPeriodLockedException.class);
    assertThat(events.stream(CostDataChangedEvent.class)).isEmpty();
  }

  @Test
  @DisplayName("F-35: only ADMIN and CLERK may record CO2 costs")
  @WithMockUser(roles = "MANAGEMENT")
  void managementMayNotRecord() {
    assertThatThrownBy(() -> co2.record(propertyId, 2025, Money.ZERO, BigDecimal.ZERO, null))
        .isInstanceOf(AccessDeniedException.class);
  }
}
