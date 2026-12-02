package de.immomaster.ledger.internal;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.YearMonth;
import java.util.Set;

/**
 * Working days for due dates (decision 2026-11-30-ledger-due-date-working-days): Monday to Friday,
 * excluding the nationwide German public holidays. Saturday is not a working day for rent payments
 * (BGH VIII ZR 129/09); state holidays are not considered in R1.
 */
final class WorkingDays {

  private static final Set<MonthDay> FIXED_HOLIDAYS =
      Set.of(
          MonthDay.of(1, 1), // Neujahr
          MonthDay.of(5, 1), // Tag der Arbeit
          MonthDay.of(10, 3), // Tag der Deutschen Einheit
          MonthDay.of(12, 25), // 1. Weihnachtstag
          MonthDay.of(12, 26)); // 2. Weihnachtstag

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
        && !isPublicHoliday(date);
  }

  /** Nationwide German public holidays, incl. the movable ones based on Easter Sunday. */
  static boolean isPublicHoliday(LocalDate date) {
    if (FIXED_HOLIDAYS.contains(MonthDay.from(date))) {
      return true;
    }
    LocalDate easter = easterSunday(date.getYear());
    return date.equals(easter.minusDays(2)) // Karfreitag
        || date.equals(easter.plusDays(1)) // Ostermontag
        || date.equals(easter.plusDays(39)) // Christi Himmelfahrt
        || date.equals(easter.plusDays(50)); // Pfingstmontag
  }

  /**
   * Easter Sunday in the Gregorian calendar (anonymous Gregorian algorithm, Meeus/Jones/Butcher).
   */
  static LocalDate easterSunday(int year) {
    int a = year % 19;
    int b = year / 100;
    int c = year % 100;
    int d = b / 4;
    int e = b % 4;
    int f = (b + 8) / 25;
    int g = (b - f + 1) / 3;
    int h = (19 * a + b - d - g + 15) % 30;
    int i = c / 4;
    int k = c % 4;
    int l = (32 + 2 * e + 2 * i - h - k) % 7;
    int m = (a + 11 * h + 22 * l) / 451;
    int month = (h + l - 7 * m + 114) / 31;
    int day = ((h + l - 7 * m + 114) % 31) + 1;
    return LocalDate.of(year, month, day);
  }
}
