package de.immomaster.masterdata;

import java.time.LocalDate;

/**
 * Block of a rental unit for a period (Sperrvermerk, F-02), e.g. renovation. A blocked unit can't
 * be rented in that period and shows status BLOCKED in the occupancy overview (F-03).
 *
 * @param validTo last blocked day (inclusive), {@code null} = open-ended
 */
public record UnitBlockSummary(LocalDate validFrom, LocalDate validTo, String reason) {

  /** Whether the block applies on the given day (both bounds inclusive). */
  public boolean covers(LocalDate date) {
    return !date.isBefore(validFrom) && (validTo == null || !date.isAfter(validTo));
  }

  /** Whether the block overlaps the period {@code [from, to]} ({@code to == null} = open-ended). */
  public boolean overlaps(LocalDate from, LocalDate to) {
    boolean startsBeforeEnd = to == null || !validFrom.isAfter(to);
    boolean endsAfterStart = validTo == null || !validTo.isBefore(from);
    return startsBeforeEnd && endsAfterStart;
  }
}
