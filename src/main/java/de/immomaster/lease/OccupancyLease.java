package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * A lease unit of a rental unit as shown in the occupancy overview (F-03): which lease held the
 * unit when, with which share and tenants.
 *
 * @param leaseId the lease
 * @param leaseNumber the lease number
 * @param share the share of the rental unit
 * @param period the days the lease held the unit, limited to the lease term; may be open-ended
 * @param leaseEnd the end of the lease, null if it runs for an indefinite period
 * @param terminationReceivedOn the day the termination was received (F-13), null if none
 * @param tenants the display names of the tenants (main tenant first)
 */
public record OccupancyLease(
    long leaseId,
    String leaseNumber,
    BigDecimal share,
    DateRange period,
    LocalDate leaseEnd,
    LocalDate terminationReceivedOn,
    List<String> tenants) {

  /** Copies the tenants. */
  public OccupancyLease {
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    Objects.requireNonNull(share, "share");
    Objects.requireNonNull(period, "period");
    tenants = List.copyOf(tenants);
  }
}
