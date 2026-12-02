package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import java.util.Objects;

/**
 * A condition period (Konditionsperiode) of a lease as engine input. Only the persons in the
 * household matter for the settlement (MSE, PNZ, R-03).
 *
 * @param leaseId the lease
 * @param valid the days the conditions apply; open end allowed
 * @param householdSize persons in the household, ≥ 0
 */
public record EngineConditionPeriod(long leaseId, DateRange valid, int householdSize) {

  /**
   * Validates the condition period.
   *
   * @throws IllegalArgumentException if the household size is negative
   */
  public EngineConditionPeriod {
    Objects.requireNonNull(valid, "valid");
    if (householdSize < 0) {
      throw new IllegalArgumentException("household size must not be negative: " + householdSize);
    }
  }
}
