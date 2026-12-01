package de.immomaster.common;

import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A period of days (glossary: Zeitraum) with an inclusive start and an inclusive end, or an open
 * end ({@code end == null}, e.g. an unlimited lease).
 *
 * @param start first day, inclusive, not null
 * @param end last day, inclusive; null means open-ended
 */
public record DateRange(LocalDate start, LocalDate end) {

  /**
   * Validates the range.
   *
   * @throws NullPointerException if start is null
   * @throws IllegalArgumentException if end is before start
   */
  public DateRange {
    Objects.requireNonNull(start, "start");
    if (end != null && end.isBefore(start)) {
      throw new IllegalArgumentException("end " + end + " is before start " + start);
    }
  }

  /**
   * Creates a closed range.
   *
   * @param start first day, inclusive
   * @param end last day, inclusive
   * @return the range
   */
  public static DateRange of(LocalDate start, LocalDate end) {
    return new DateRange(start, Objects.requireNonNull(end, "end"));
  }

  /**
   * Creates an open-ended range.
   *
   * @param start first day, inclusive
   * @return the range without end
   */
  public static DateRange from(LocalDate start) {
    return new DateRange(start, null);
  }

  /**
   * Creates the range of a calendar month.
   *
   * @param month the month
   * @return first to last day of the month
   */
  public static DateRange ofMonth(YearMonth month) {
    return new DateRange(month.atDay(1), month.atEndOfMonth());
  }

  /**
   * Creates the range of a calendar year (default settlement period, R-01).
   *
   * @param year the year, e.g. 2025
   * @return 1 January to 31 December
   */
  public static DateRange ofYear(int year) {
    Year y = Year.of(year);
    return new DateRange(y.atDay(1), y.atMonth(12).atEndOfMonth());
  }

  /**
   * Returns whether the range has no end.
   *
   * @return true if open-ended
   */
  public boolean isOpen() {
    return end == null;
  }

  /**
   * Returns whether the day lies inside the range (both ends inclusive).
   *
   * @param date the day
   * @return true if start ≤ date ≤ end
   */
  public boolean contains(LocalDate date) {
    return !date.isBefore(start) && (end == null || !date.isAfter(end));
  }

  /**
   * Returns whether this range shares at least one day with the other (e.g. overlapping occupancy,
   * F-16).
   *
   * @param other the other range
   * @return true if they overlap
   */
  public boolean overlaps(DateRange other) {
    return intersection(other).isPresent();
  }

  /**
   * Returns the days both ranges have in common.
   *
   * @param other the other range
   * @return the common range, or empty if they do not overlap
   */
  public Optional<DateRange> intersection(DateRange other) {
    LocalDate newStart = start.isAfter(other.start) ? start : other.start;
    LocalDate newEnd;
    if (end == null) {
      newEnd = other.end;
    } else if (other.end == null) {
      newEnd = end;
    } else {
      newEnd = end.isBefore(other.end) ? end : other.end;
    }
    if (newEnd != null && newEnd.isBefore(newStart)) {
      return Optional.empty();
    }
    return Optional.of(new DateRange(newStart, newEnd));
  }

  /**
   * Counts the days including both ends (R-01: Tage = Ende − Beginn + 1).
   *
   * @return the number of days, at least 1
   * @throws IllegalStateException if the range is open-ended
   */
  public long days() {
    return ChronoUnit.DAYS.between(start, requireEnd()) + 1;
  }

  /**
   * Splits the range into one part per calendar month, e.g. for pro-rata monthly charges (R-10).
   * The first and last part may be partial months.
   *
   * @return the parts in chronological order
   * @throws IllegalStateException if the range is open-ended
   */
  public List<DateRange> splitByMonth() {
    LocalDate last = requireEnd();
    List<DateRange> parts = new ArrayList<>();
    LocalDate partStart = start;
    while (!partStart.isAfter(last)) {
      LocalDate monthEnd = YearMonth.from(partStart).atEndOfMonth();
      LocalDate partEnd = monthEnd.isBefore(last) ? monthEnd : last;
      parts.add(new DateRange(partStart, partEnd));
      partStart = partEnd.plusDays(1);
    }
    return parts;
  }

  /**
   * Splits the range into one part per calendar year.
   *
   * @return the parts in chronological order
   * @throws IllegalStateException if the range is open-ended
   */
  public List<DateRange> splitByYear() {
    LocalDate last = requireEnd();
    List<DateRange> parts = new ArrayList<>();
    LocalDate partStart = start;
    while (!partStart.isAfter(last)) {
      LocalDate yearEnd = partStart.withDayOfYear(partStart.lengthOfYear());
      LocalDate partEnd = yearEnd.isBefore(last) ? yearEnd : last;
      parts.add(new DateRange(partStart, partEnd));
      partStart = partEnd.plusDays(1);
    }
    return parts;
  }

  private LocalDate requireEnd() {
    if (end == null) {
      throw new IllegalStateException("open-ended range starting " + start + " has no length");
    }
    return end;
  }
}
