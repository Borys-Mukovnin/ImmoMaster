package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import de.immomaster.common.DateRange;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Deadline monitoring (F-47, E-21) with mocked repository and neighbour modules. */
class SettlementDeadlineServiceTest {

  private static final long PROPERTY = 7L;
  private static final long OTHER_PROPERTY = 1000L;

  private final SettlementPeriodRepository periods = mock(SettlementPeriodRepository.class);
  private final PropertyService properties = mock(PropertyService.class);
  private final LeaseService leases = mock(LeaseService.class);
  private final SettlementDeadlineServiceImpl service =
      new SettlementDeadlineServiceImpl(
          periods,
          properties,
          leases,
          SystemParameters.of(
              Map.of(
                  "settlement.deadline-months", "12",
                  "settlement.deadline-warning-months", "3")));

  @BeforeEach
  void setUp() {
    when(periods.findByStatusInOrderByPeriodEndAsc(any())).thenReturn(List.of());
    when(periods.findByYearIn(any())).thenReturn(List.of());
    when(properties.findAll()).thenReturn(List.of(property(PROPERTY), property(OTHER_PROPERTY)));
    when(properties.findById(PROPERTY)).thenReturn(Optional.of(property(PROPERTY)));
    when(leases.leasesOfProperty(anyLong(), any())).thenReturn(List.of());
  }

  @Test
  @DisplayName("T-31: period 2025 not released on 01.10.2026 warns with deadline 31.12.2026")
  void t31() {
    openPeriods(period(1L, PROPERTY, 2025, SettlementStatus.CALCULATED));

    assertThat(service.deadlines(null, LocalDate.of(2026, 10, 1)))
        .containsExactly(
            new SettlementDeadline(
                PROPERTY,
                2025,
                1L,
                SettlementStatus.CALCULATED,
                LocalDate.of(2026, 12, 31),
                true,
                false));
  }

  @Test
  @DisplayName("E-21: the warning starts 3 months before the deadline, not earlier")
  void warningStart() {
    openPeriods(period(1L, PROPERTY, 2025, SettlementStatus.OPEN));

    assertThat(service.deadlines(null, LocalDate.of(2026, 9, 29)).getFirst().warning()).isFalse();
    assertThat(service.deadlines(null, LocalDate.of(2026, 9, 30)).getFirst().warning()).isTrue();
  }

  @Test
  @DisplayName("F-47: an unreleased period stays listed after the deadline, as expired")
  void expired() {
    openPeriods(period(1L, PROPERTY, 2024, SettlementStatus.OPEN));

    SettlementDeadline onDeadline = service.deadlines(null, LocalDate.of(2025, 12, 31)).getFirst();
    assertThat(onDeadline.expired()).isFalse();
    SettlementDeadline after = service.deadlines(null, LocalDate.of(2026, 1, 1)).getFirst();
    assertThat(after.deadline()).isEqualTo(LocalDate.of(2025, 12, 31));
    assertThat(after.warning()).isTrue();
    assertThat(after.expired()).isTrue();
  }

  @Test
  @DisplayName("F-47: a year without a period counts if the property had a lease in it")
  void missingPeriod() {
    when(leases.leasesOfProperty(PROPERTY, DateRange.ofYear(2025))).thenReturn(List.of(lease()));

    assertThat(service.deadlines(null, LocalDate.of(2026, 10, 1)))
        .containsExactly(
            new SettlementDeadline(
                PROPERTY, 2025, null, null, LocalDate.of(2026, 12, 31), true, false));
    assertThat(service.deadlines(null, LocalDate.of(2026, 10, 1)).getFirst().periodCreated())
        .isFalse();
  }

  @Test
  @DisplayName("F-47: no entry for a year without leases, a released period or the running year")
  void noEntry() {
    when(leases.leasesOfProperty(eq(OTHER_PROPERTY), any())).thenReturn(List.of(lease()));
    SettlementPeriod released = period(2L, OTHER_PROPERTY, 2025, SettlementStatus.RELEASED);
    when(periods.findByYearIn(any())).thenReturn(List.of(released));

    // PROPERTY has no lease; OTHER_PROPERTY's 2025 is released; 2026 has not ended
    assertThat(service.deadlines(null, LocalDate.of(2026, 10, 1))).isEmpty();
  }

  @Test
  @DisplayName("F-47: a missing year whose deadline has passed is not reported")
  void oldMissingYear() {
    when(leases.leasesOfProperty(eq(PROPERTY), any())).thenReturn(List.of(lease()));

    assertThat(service.deadlines(PROPERTY, LocalDate.of(2026, 10, 1)))
        .extracting(SettlementDeadline::year)
        .containsExactly(2025);
  }

  @Test
  @DisplayName("F-47: a missing year is listed on its deadline day, not the day after")
  void missingYearBoundary() {
    when(leases.leasesOfProperty(eq(PROPERTY), any())).thenReturn(List.of(lease()));

    assertThat(service.deadlines(PROPERTY, LocalDate.of(2026, 12, 31)))
        .extracting(SettlementDeadline::year)
        .containsExactly(2025);
    assertThat(service.deadlines(PROPERTY, LocalDate.of(2027, 1, 1)))
        .extracting(SettlementDeadline::year)
        .containsExactly(2026);
  }

  @Test
  @DisplayName("F-47: filters by property and sorts by deadline")
  void filterAndOrder() {
    openPeriods(
        period(1L, PROPERTY, 2024, SettlementStatus.OPEN),
        period(2L, OTHER_PROPERTY, 2025, SettlementStatus.OPEN),
        period(3L, PROPERTY, 2025, SettlementStatus.OPEN));

    assertThat(service.deadlines(null, LocalDate.of(2026, 10, 1)))
        .extracting(SettlementDeadline::periodId)
        .containsExactly(1L, 3L, 2L);
    assertThat(service.deadlines(PROPERTY, LocalDate.of(2026, 10, 1)))
        .extracting(SettlementDeadline::periodId)
        .containsExactly(1L, 3L);
    assertThat(service.deadlines(OTHER_PROPERTY, LocalDate.of(2026, 10, 1)))
        .extracting(SettlementDeadline::periodId)
        .containsExactly(2L);
    assertThat(service.deadlines(99L, LocalDate.of(2026, 10, 1))).isEmpty();
  }

  @Test
  @DisplayName("E-21: the deadline is 12 months after the end of a non-calendar period")
  void nonCalendarPeriod() {
    DateRange period = new DateRange(LocalDate.of(2025, 7, 1), LocalDate.of(2026, 6, 30));
    assertThat(SettlementDeadlineServiceImpl.deadlineOf(period, 12))
        .isEqualTo(LocalDate.of(2027, 6, 30));
  }

  @Test
  @DisplayName("E-21: with a longer deadline, more ended years without a period are checked")
  void candidateYears() {
    assertThat(SettlementDeadlineServiceImpl.missingCandidateYears(LocalDate.of(2026, 10, 1), 12))
        .containsExactly(2025);
    assertThat(SettlementDeadlineServiceImpl.missingCandidateYears(LocalDate.of(2026, 10, 1), 24))
        .containsExactly(2025, 2024);
  }

  private void openPeriods(SettlementPeriod... open) {
    when(periods.findByStatusInOrderByPeriodEndAsc(any())).thenReturn(List.of(open));
    when(periods.findByYearIn(any())).thenReturn(List.of(open));
  }

  private static SettlementPeriod period(
      long id, long propertyId, int year, SettlementStatus status) {
    SettlementPeriod period = new SettlementPeriod(propertyId, year, DateRange.ofYear(year));
    ReflectionTestUtils.setField(period, "id", id);
    ReflectionTestUtils.setField(period, "status", status);
    return period;
  }

  private static PropertySummary property(long id) {
    return new PropertySummary(id, "Objekt " + id, null, true);
  }

  private static LeaseSummary lease() {
    return new LeaseSummary(
        1L, "MV-1", LeaseType.RESIDENTIAL, PROPERTY, LocalDate.of(2020, 1, 1), null, false);
  }
}
