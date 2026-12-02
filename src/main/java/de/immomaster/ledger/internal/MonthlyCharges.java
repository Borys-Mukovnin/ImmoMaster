package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Pure calculation of the monthly charge amounts and due date (F-20, R-10, E-04, E-17). */
final class MonthlyCharges {

  /** The due date is the 3rd working day of the month (§ 556b BGB, decision on working days). */
  static final int DUE_WORKING_DAY = 3;

  private MonthlyCharges() {}

  /**
   * Amount per charge type for one month: each component's monthly amount × days it applies / days
   * in month (R-10, days inclusive of both ends per E-04), summed per type at the intermediate
   * scale and rounded to cents only at the end (R-12). Several components of one type (e.g.
   * additional rent for a garage and a parking space) give one line.
   *
   * @return in the order of {@link ChargeType}; a type is present if the month has a component of
   *     it, even with amount 0
   */
  static Map<ChargeType, Money> amounts(YearMonth month, List<MonthlyRentComponent> components) {
    long daysInMonth = month.lengthOfMonth();
    Map<ChargeType, Money> sums = new EnumMap<>(ChargeType.class);
    for (MonthlyRentComponent component : components) {
      long days = component.validWithinMonth().days();
      Money share =
          days == daysInMonth
              ? component.monthlyAmount()
              : component.monthlyAmount().times(days).dividedBy(daysInMonth);
      sums.merge(ChargeType.valueOf(component.type().name()), share, Money::plus);
    }
    sums.replaceAll((type, sum) -> sum.rounded());
    return sums;
  }

  /**
   * Due date of a month's charges: the 3rd working day. If the lease starts later in that month,
   * the first working day on or after the start (decision 2026-12-02-ledger-first-month-due-date).
   */
  static LocalDate dueDate(YearMonth month, LocalDate leaseStart) {
    LocalDate regular = WorkingDays.nthWorkingDay(month, DUE_WORKING_DAY);
    if (!leaseStart.isAfter(regular)) {
      return regular;
    }
    LocalDate day = leaseStart;
    while (!WorkingDays.isWorkingDay(day)) {
      day = day.plusDays(1);
    }
    return day;
  }
}
