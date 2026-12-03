package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A lease unit as it is about to be saved, checked by {@link OccupancyService#checkOccupancy}
 * (F-16, BR-03) before the lease is stored.
 *
 * @param rentalUnitId the rental unit (masterdata)
 * @param share the share of the unit, 0 &lt; share ≤ 1
 * @param period the days the lease holds the unit: the lease unit's validity within the lease term;
 *     may be open-ended
 */
public record PlannedOccupancy(long rentalUnitId, BigDecimal share, DateRange period) {

  public PlannedOccupancy {
    Objects.requireNonNull(share, "share");
    Objects.requireNonNull(period, "period");
    if (share.signum() <= 0 || share.compareTo(BigDecimal.ONE) > 0) {
      throw new IllegalArgumentException("share must be > 0 and <= 1: " + share);
    }
  }
}
