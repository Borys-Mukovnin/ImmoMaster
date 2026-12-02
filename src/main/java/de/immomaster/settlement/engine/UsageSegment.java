package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A usage segment (Nutzungsabschnitt, R-02): a stretch of days in which a lease used a rental unit
 * with constant share and household size, or a vacancy segment of a unit's free share.
 *
 * @param rentalUnitId the rental unit
 * @param leaseId the lease, or null for vacancy
 * @param leaseUnitId the lease unit, or null for vacancy
 * @param share the used share (lease) or the free share (vacancy), 0 &lt; share ≤ 1
 * @param householdSize persons in the household; 0 for vacancy
 * @param range the days of the segment, a closed range within the settlement period
 */
public record UsageSegment(
    long rentalUnitId,
    Long leaseId,
    Long leaseUnitId,
    BigDecimal share,
    int householdSize,
    DateRange range) {

  /** Validates the segment. */
  public UsageSegment {
    Objects.requireNonNull(share, "share");
    Objects.requireNonNull(range, "range");
    if (range.isOpen()) {
      throw new IllegalArgumentException("usage segment needs an end date");
    }
    if (share.signum() <= 0 || share.compareTo(BigDecimal.ONE) > 0) {
      throw new IllegalArgumentException("share must be > 0 and <= 1: " + share);
    }
    if ((leaseId == null) != (leaseUnitId == null)) {
      throw new IllegalArgumentException("lease and lease unit must both be set or both be null");
    }
    if (householdSize < 0 || (leaseId == null && householdSize != 0)) {
      throw new IllegalArgumentException("invalid household size: " + householdSize);
    }
  }

  /**
   * Returns the days of the segment: end − start + 1 (R-02, E-04).
   *
   * @return the days, at least 1
   */
  public long days() {
    return range.days();
  }

  /**
   * Returns whether this is a vacancy segment.
   *
   * @return true if no lease uses the share
   */
  public boolean isVacancy() {
    return leaseId == null;
  }
}
