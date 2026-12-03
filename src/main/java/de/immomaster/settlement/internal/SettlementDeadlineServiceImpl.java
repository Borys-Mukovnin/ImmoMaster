package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.LeaseService;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Deadline monitoring (F-47, E-21). See {@link SettlementDeadlineService} for the rules. */
@Service
@Transactional(readOnly = true)
class SettlementDeadlineServiceImpl implements SettlementDeadlineService {

  static final String DEADLINE_MONTHS = "settlement.deadline-months";
  static final String WARNING_MONTHS = "settlement.deadline-warning-months";

  private static final List<SettlementStatus> NOT_RELEASED =
      List.of(SettlementStatus.OPEN, SettlementStatus.CALCULATED);

  private final SettlementPeriodRepository periods;
  private final PropertyService properties;
  private final LeaseService leases;
  private final SystemParameters parameters;

  SettlementDeadlineServiceImpl(
      SettlementPeriodRepository periods,
      PropertyService properties,
      LeaseService leases,
      SystemParameters parameters) {
    this.periods = periods;
    this.properties = properties;
    this.leases = leases;
    this.parameters = parameters;
  }

  @Override
  public List<SettlementDeadline> deadlines(Long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    int deadlineMonths = parameters.getInt(DEADLINE_MONTHS);
    int warningMonths = parameters.getInt(WARNING_MONTHS);
    List<SettlementDeadline> result = new ArrayList<>();

    for (SettlementPeriod period : periods.findByStatusInOrderByPeriodEndAsc(NOT_RELEASED)) {
      if (propertyId == null || propertyId.equals(period.getPropertyId())) {
        result.add(
            entry(
                period.getPropertyId(),
                period.getYear(),
                period.getId(),
                period.getStatus(),
                period.getPeriod(),
                referenceDate,
                deadlineMonths,
                warningMonths));
      }
    }

    List<Integer> candidateYears = missingCandidateYears(referenceDate, deadlineMonths);
    // any existing period (also a released one) covers its year; one query for all candidates
    Set<String> existing = new HashSet<>();
    for (SettlementPeriod period : periods.findByYearIn(candidateYears)) {
      existing.add(period.getPropertyId() + "/" + period.getYear());
    }
    Set<Long> candidateProperties = propertyIds(propertyId);
    for (int year : candidateYears) {
      DateRange calendarYear = DateRange.ofYear(year);
      for (long property : candidateProperties) {
        if (!existing.contains(property + "/" + year)
            && !leases.leasesOfProperty(property, calendarYear).isEmpty()) {
          result.add(
              entry(
                  property,
                  year,
                  null,
                  null,
                  calendarYear,
                  referenceDate,
                  deadlineMonths,
                  warningMonths));
        }
      }
    }

    result.sort(
        Comparator.comparing(SettlementDeadline::deadline)
            .thenComparingLong(SettlementDeadline::propertyId)
            .thenComparingInt(SettlementDeadline::year));
    return List.copyOf(result);
  }

  /** The deadline of a settlement period: its end plus the configured months (E-21). */
  static LocalDate deadlineOf(DateRange period, int deadlineMonths) {
    return period.end().plusMonths(deadlineMonths);
  }

  /**
   * Calendar years that have ended before the reference date and whose deadline has not passed.
   * Older years without a period are not reported, because the deadline can no longer be met and
   * the system may not have been in use then.
   */
  static List<Integer> missingCandidateYears(LocalDate referenceDate, int deadlineMonths) {
    List<Integer> years = new ArrayList<>();
    for (int year = referenceDate.getYear() - 1; ; year--) {
      if (referenceDate.isAfter(deadlineOf(DateRange.ofYear(year), deadlineMonths))) {
        return years;
      }
      years.add(year);
    }
  }

  private Set<Long> propertyIds(Long propertyId) {
    if (propertyId != null) {
      return properties.findById(propertyId).isPresent() ? Set.of(propertyId) : Set.of();
    }
    Set<Long> ids = new HashSet<>();
    // inactive properties too: a property given up during the year still needs its settlement
    for (PropertySummary property : properties.findAll()) {
      ids.add(property.id());
    }
    return ids;
  }

  private static SettlementDeadline entry(
      long propertyId,
      int year,
      Long periodId,
      SettlementStatus status,
      DateRange period,
      LocalDate referenceDate,
      int deadlineMonths,
      int warningMonths) {
    LocalDate deadline = deadlineOf(period, deadlineMonths);
    boolean warning = !referenceDate.isBefore(deadline.minusMonths(warningMonths));
    boolean expired = referenceDate.isAfter(deadline);
    return new SettlementDeadline(propertyId, year, periodId, status, deadline, warning, expired);
  }
}
