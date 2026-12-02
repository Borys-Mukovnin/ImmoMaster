package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.common.period.SettlementPeriodLockedException;
import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.DegreeDayTable;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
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

/** Degree-day table maintenance against a real database; each test is rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(roles = "CLERK")
class DegreeDayServiceTests {

  /** The 2025 table as far as T-04/T-05 determine it (see the engine tests, #90). */
  static final List<BigDecimal> TABLE_2025 =
      values("170", "150", "130", "80", "40", "14", "13", "13", "30", "80", "120", "160");

  @Autowired DegreeDayService degreeDays;
  @Autowired DegreeDayFactorRepository factors;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired ApplicationEvents events;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long propertyId;

  @BeforeEach
  void setUp() {
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(LocalDate.class));
    Mockito.doReturn(false).when(lock).isLocked(anyLong(), any(DateRange.class));
    jdbc.update("DELETE FROM degree_day_factor");
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Test', 'Teststraße', '1', '12345', 'Teststadt') RETURNING id",
            Long.class);
  }

  static List<BigDecimal> values(String... v) {
    return java.util.Arrays.stream(v).map(BigDecimal::new).toList();
  }

  @Test
  @DisplayName("F-37: a table with 12 values summing to 1,000 is stored and read back")
  void saveAndRead() {
    degreeDays.saveTable(2025, TABLE_2025, null);
    em.flush();
    em.clear();
    assertThat(degreeDays.validFromYears()).containsExactly(2025);
    DegreeDayTable table = degreeDays.table(2025).orElseThrow();
    assertThat(table.forMonth(1)).isEqualByComparingTo("170");
    assertThat(table.forMonth(12)).isEqualByComparingTo("160");
    assertThat(degreeDays.table(2024)).isEmpty();
  }

  @Test
  @DisplayName("F-37: the table valid for a year is the newest one not after that year")
  void tableFor() {
    degreeDays.saveTable(
        2020,
        values("100", "100", "80", "80", "80", "80", "80", "80", "80", "80", "80", "80"),
        null);
    degreeDays.saveTable(2025, TABLE_2025, null);
    assertThat(degreeDays.tableFor(2019)).isEmpty();
    assertThat(degreeDays.tableFor(2024))
        .get()
        .extracting(DegreeDayTable::validFromYear)
        .isEqualTo(2020);
    assertThat(degreeDays.tableFor(2025))
        .get()
        .extracting(DegreeDayTable::validFromYear)
        .isEqualTo(2025);
    assertThat(degreeDays.tableFor(2030))
        .get()
        .extracting(DegreeDayTable::validFromYear)
        .isEqualTo(2025);
  }

  @Test
  @DisplayName("F-37: saving again with the current version replaces the 12 rows")
  void replace() {
    degreeDays.saveTable(2025, TABLE_2025, null);
    em.flush();
    long versionBefore = degreeDays.tableVersion(2025).orElseThrow();
    List<BigDecimal> changed = new ArrayList<>(TABLE_2025);
    changed.set(0, new BigDecimal("160"));
    changed.set(1, new BigDecimal("160"));
    degreeDays.saveTable(2025, changed, versionBefore);
    em.flush();
    em.clear();
    List<DegreeDayFactor> rows = factors.findByValidFromYearOrderByMonthAsc(2025);
    assertThat(rows).hasSize(12);
    assertThat(rows.getFirst().getPerMille()).isEqualByComparingTo("160");
    assertThat(degreeDays.tableVersion(2025)).contains(versionBefore + 1);
    assertThat(degreeDays.tableVersion(2024)).isEmpty();
  }

  @Test
  @DisplayName("F-85: a save based on an outdated version is rejected instead of overwriting")
  void optimisticLocking() {
    degreeDays.saveTable(2025, TABLE_2025, null);
    em.flush();
    long seenByBoth = degreeDays.tableVersion(2025).orElseThrow();
    List<BigDecimal> firstUsersChange = new ArrayList<>(TABLE_2025);
    firstUsersChange.set(0, new BigDecimal("160"));
    firstUsersChange.set(1, new BigDecimal("160"));
    degreeDays.saveTable(2025, firstUsersChange, seenByBoth); // first user saves a change
    em.flush();
    assertThatThrownBy(() -> degreeDays.saveTable(2025, TABLE_2025, seenByBoth))
        .isInstanceOf(OptimisticLockingFailureException.class);
    // two users creating the same new year: the second one is told, no unique-key error
    assertThatThrownBy(() -> degreeDays.saveTable(2025, TABLE_2025, null))
        .isInstanceOf(OptimisticLockingFailureException.class);
  }

  @Test
  @DisplayName("BR-07: a value above 1,000 is rejected")
  void valueAbove1000() {
    List<BigDecimal> tooHigh = new ArrayList<>(java.util.Collections.nCopies(12, BigDecimal.ZERO));
    tooHigh.set(0, new BigDecimal("1001"));
    tooHigh.set(1, new BigDecimal("-1"));
    assertThatThrownBy(() -> degreeDays.saveTable(2025, tooHigh, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zwischen 0 und 1.000");
  }

  @Test
  @DisplayName("BR-07: the sum must be exactly 1,000 and each value 0–1,000 (German messages)")
  void br07() {
    List<BigDecimal> sum999 = new ArrayList<>(TABLE_2025);
    sum999.set(0, new BigDecimal("169"));
    assertThatThrownBy(() -> degreeDays.saveTable(2025, sum999, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("genau 1.000")
        .hasMessageContaining("999");
    List<BigDecimal> negative = new ArrayList<>(TABLE_2025);
    negative.set(0, new BigDecimal("-1"));
    negative.set(1, new BigDecimal("321"));
    assertThatThrownBy(() -> degreeDays.saveTable(2025, negative, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("zwischen 0 und 1.000");
    assertThatThrownBy(() -> degreeDays.saveTable(2025, TABLE_2025.subList(0, 11), null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("12 Monate");
    List<BigDecimal> withNull = new ArrayList<>(TABLE_2025);
    withNull.set(5, null);
    assertThatThrownBy(() -> degreeDays.saveTable(2025, withNull, null))
        .isInstanceOf(BusinessException.class);
    List<BigDecimal> tooPrecise = new ArrayList<>(TABLE_2025);
    tooPrecise.set(0, new BigDecimal("169.9995"));
    tooPrecise.set(1, new BigDecimal("150.0005"));
    assertThatThrownBy(() -> degreeDays.saveTable(2025, tooPrecise, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Nachkommastellen");
    assertThatThrownBy(() -> degreeDays.saveTable(1999, TABLE_2025, null))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Gültigkeitsjahr");
    assertThat(degreeDays.validFromYears()).isEmpty();
  }

  @Test
  @DisplayName("BR-08: a table is rejected if a property has a released period in its years")
  void settlementLock() {
    degreeDays.saveTable(2026, TABLE_2025, null);
    // 2025 is released: a table from 2025 applies to 2025 only (2026 has its own table)
    Mockito.doReturn(true)
        .when(lock)
        .isLocked(eq(propertyId), argThat((DateRange r) -> r.contains(LocalDate.of(2025, 6, 1))));
    assertThatThrownBy(() -> degreeDays.saveTable(2025, TABLE_2025, null))
        .isInstanceOf(SettlementPeriodLockedException.class);
    // a table from 2027 does not touch 2025
    degreeDays.saveTable(2027, TABLE_2025, null);
    assertThat(degreeDays.validFromYears()).containsExactly(2026, 2027);
  }

  @Test
  @DisplayName("2.3.3: saving notifies settlement for every property and affected year")
  void events() {
    degreeDays.saveTable(2026, TABLE_2025, null);
    events.clear();
    degreeDays.saveTable(2024, TABLE_2025, null);
    // the 2024 table applies to 2024 and 2025 (2026 has its own)
    assertThat(events.stream(CostDataChangedEvent.class).filter(e -> e.propertyId() == propertyId))
        .containsExactlyInAnyOrder(
            new CostDataChangedEvent(propertyId, 2024), new CostDataChangedEvent(propertyId, 2025));
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: management may read the table but not change it")
  void managementReadOnly() {
    assertThat(degreeDays.validFromYears()).isEmpty();
    assertThatThrownBy(() -> degreeDays.saveTable(2025, TABLE_2025, null))
        .isInstanceOf(AccessDeniedException.class);
  }
}
