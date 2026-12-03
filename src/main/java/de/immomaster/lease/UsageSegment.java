package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Usage segment (Nutzungsabschnitt): a run of days in which the same lease units occupy a rental
 * unit. Days without any lease unit are vacancy (E-10); vacancy is derived here and never stored.
 *
 * @param rentalUnitId the rental unit
 * @param period the days of the segment; open-ended only if the requested period was
 * @param occupants the lease units holding the unit on these days, ordered by lease unit ID; empty
 *     for a vacant segment
 */
public record UsageSegment(long rentalUnitId, DateRange period, List<Occupant> occupants) {

  public UsageSegment {
    Objects.requireNonNull(period, "period");
    occupants = List.copyOf(occupants);
  }

  /**
   * Returns the sum of the occupants' shares.
   *
   * @return between 0 and 1 for data saved through {@link OccupancyService#checkOccupancy}; data
   *     that bypassed the check can exceed 1 and then gives a negative {@link #vacantShare()}
   */
  public BigDecimal occupiedShare() {
    return occupants.stream().map(Occupant::share).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /**
   * Returns the share that is vacant on these days (E-10), borne by the landlord.
   *
   * @return 1 minus the occupied share
   */
  public BigDecimal vacantShare() {
    return BigDecimal.ONE.subtract(occupiedShare());
  }

  /**
   * Returns whether no lease unit holds the rental unit on these days.
   *
   * @return true for a fully vacant segment
   */
  public boolean isVacant() {
    return occupants.isEmpty();
  }

  /**
   * A lease unit holding a rental unit during a segment.
   *
   * @param leaseId the lease
   * @param leaseUnitId the lease unit
   * @param share its share of the rental unit
   */
  public record Occupant(long leaseId, long leaseUnitId, BigDecimal share) {

    public Occupant {
      Objects.requireNonNull(share, "share");
    }
  }
}
