package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A lease unit (Vertragsposition) as engine input: which lease uses which rental unit, with which
 * share and when.
 *
 * @param leaseUnitId the lease unit
 * @param leaseId the lease (the party of the settlement)
 * @param rentalUnitId the rental unit
 * @param share the share of the unit, 0 &lt; share ≤ 1 (e.g. 0.5 for half a garage)
 * @param active the days the lease unit is in force; open end allowed
 */
public record EngineLeaseUnit(
    long leaseUnitId, long leaseId, long rentalUnitId, BigDecimal share, DateRange active) {

  /**
   * Validates the lease unit.
   *
   * @throws IllegalArgumentException if the share is not in (0, 1]
   */
  public EngineLeaseUnit {
    Objects.requireNonNull(share, "share");
    Objects.requireNonNull(active, "active");
    if (share.signum() <= 0 || share.compareTo(BigDecimal.ONE) > 0) {
      throw new IllegalArgumentException("share must be > 0 and <= 1: " + share);
    }
  }
}
