package de.immomaster.masterdata;

import de.immomaster.common.DateRange;
import java.time.LocalDate;

/**
 * Block of a rental unit for a period (Sperrvermerk, F-02), e.g. renovation. A blocked unit can't
 * be rented in that period and shows status BLOCKED in the occupancy overview (F-03).
 *
 * @param period blocked days, both ends inclusive; open-ended if the block has no end date
 */
public record UnitBlockSummary(DateRange period, String reason) {

  /** Whether the block applies on the given day. */
  public boolean covers(LocalDate date) {
    return period.contains(date);
  }
}
