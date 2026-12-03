package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * An existing lease unit that, together with a planned one, occupies a rental unit by more than 1
 * on some day (F-16, BR-03).
 *
 * @param rentalUnitId the rental unit
 * @param unitCode the code of the rental unit, e.g. {@code EG_L}
 * @param leaseId the conflicting lease
 * @param leaseNumber its number, e.g. {@code V-2025-014}
 * @param draft whether the conflicting lease is still a draft (drafts reserve their units too)
 * @param period the days the conflicting lease holds the unit; may be open-ended
 * @param share the share it holds
 */
public record OccupancyConflict(
    long rentalUnitId,
    String unitCode,
    long leaseId,
    String leaseNumber,
    boolean draft,
    DateRange period,
    BigDecimal share) {

  public OccupancyConflict {
    Objects.requireNonNull(unitCode, "unitCode");
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    Objects.requireNonNull(period, "period");
    Objects.requireNonNull(share, "share");
  }
}
