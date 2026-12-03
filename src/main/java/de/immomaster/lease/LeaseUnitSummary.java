package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Read-only view of a lease unit (Vertragsposition, F-10): which lease uses which rental unit, with
 * which share and when.
 *
 * @param leaseUnitId the lease unit
 * @param leaseId the lease
 * @param rentalUnitId the rental unit (masterdata)
 * @param share the share of the unit, 0 &lt; share ≤ 1 (e.g. 0.5 for half a garage)
 * @param active the days the lease unit is in force: its validity within the lease term, not cut to
 *     any requested period; may be open-ended
 */
public record LeaseUnitSummary(
    long leaseUnitId, long leaseId, long rentalUnitId, BigDecimal share, DateRange active) {

  public LeaseUnitSummary {
    Objects.requireNonNull(share, "share");
    Objects.requireNonNull(active, "active");
  }
}
