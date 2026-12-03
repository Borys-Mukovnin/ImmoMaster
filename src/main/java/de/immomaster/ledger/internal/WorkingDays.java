package de.immomaster.ledger.internal;

import de.immomaster.common.time.PublicHolidays;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;

/**
 * Working days for due dates (decision 2026-11-30-ledger-due-date-working-days): Monday to Friday,
 * excluding the nationwide German public holidays ({@link PublicHolidays}, shared with lease).
 * Saturday is not a working day for rent payments (BGH VIII ZR 129/09); state holidays are not
 * considered in R1.
 */
final class WorkingDays {

  private WorkingDays() {}

  /**
   * Returns the n-th working day of a month, e.g. the 3rd for the due date of rent (§ 556b BGB).
   *
   * @param month the month
   * @param n 1 or more
   * @return the date
   */
  static LocalDate nthWorkingDay(YearMonth month, int n) {
    if (n < 1) {
      throw new IllegalArgumentException("n must be >= 1, was " + n);
    }
    LocalDate day = month.atDay(1);
    int found = 0;
    while (true) {
      if (isWorkingDay(day)) {
        found++;
        if (found == n) {
          return day;
        }
      }
      day = day.plusDays(1);
    }
  }

  /** Whether the date is Monday to Friday and not a nationwide public holiday. */
  static boolean isWorkingDay(LocalDate date) {
    DayOfWeek dayOfWeek = date.getDayOfWeek();
    return dayOfWeek != DayOfWeek.SATURDAY
        && dayOfWeek != DayOfWeek.SUNDAY
        && !PublicHolidays.isNationwideHoliday(date);
  }
}
