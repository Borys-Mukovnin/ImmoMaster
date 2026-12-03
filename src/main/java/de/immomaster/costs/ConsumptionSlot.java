package de.immomaster.costs;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A user that needs a consumption value for a settlement year (F-36): a lease unit in use in the
 * year, or the vacancy of a rental unit.
 *
 * @param rentalUnitId the rental unit
 * @param rentalUnitCode the unit code
 * @param leaseUnitId the lease unit, or null for vacancy
 * @param leaseNumber the lease number, or null for vacancy
 * @param period the days of the year the lease unit was in use, or from the first to the last day
 *     of vacancy
 * @param value the recorded value, or null if none yet
 * @param outdated true for a stored value whose user no longer exists in the year (e.g. the lease
 *     was shortened); it can only be removed, and the settlement can't be calculated until then
 */
public record ConsumptionSlot(
    long rentalUnitId,
    String rentalUnitCode,
    Long leaseUnitId,
    String leaseNumber,
    DateRange period,
    BigDecimal value,
    boolean outdated) {

  /** Validates the slot. */
  public ConsumptionSlot {
    Objects.requireNonNull(rentalUnitCode, "rentalUnitCode");
    Objects.requireNonNull(period, "period");
  }

  /**
   * Returns whether the slot is the vacancy of the rental unit.
   *
   * @return true if no lease unit holds it
   */
  public boolean isVacancy() {
    return leaseUnitId == null;
  }
}
