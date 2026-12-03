package de.immomaster.common.time;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

/**
 * The nationwide German public holidays, for working-day rules: the due date of rent (ledger,
 * decision 2026-11-30-ledger-due-date-working-days) and the 3rd working day of a termination
 * (lease, § 573c BGB). Which weekdays count as working days differs between those rules, so the
 * modules apply it themselves. State holidays are not considered in R1.
 */
public final class PublicHolidays {

  private static final Set<MonthDay> FIXED_HOLIDAYS =
      Set.of(
          MonthDay.of(1, 1), // Neujahr
          MonthDay.of(5, 1), // Tag der Arbeit
          MonthDay.of(10, 3), // Tag der Deutschen Einheit
          MonthDay.of(12, 25), // 1. Weihnachtstag
          MonthDay.of(12, 26)); // 2. Weihnachtstag

  private PublicHolidays() {}

  /**
   * Whether the date is a nationwide public holiday in Germany, including the movable ones based on
   * Easter Sunday (Good Friday, Easter Monday, Ascension Day, Whit Monday).
   *
   * @param date the date
   * @return {@code true} for a nationwide public holiday
   */
  public static boolean isNationwideHoliday(LocalDate date) {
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
   *
   * @param year the year
   * @return the date of Easter Sunday
   */
  public static LocalDate easterSunday(int year) {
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
