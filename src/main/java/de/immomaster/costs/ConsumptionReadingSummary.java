package de.immomaster.costs;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A recorded consumption value (Verbrauchswert, F-36) of a lease unit, or of a vacant rental unit
 * when {@code leaseUnitId} is null, for a settlement year and allocation key (usually WVZ).
 *
 * @param id the reading ID
 * @param propertyId the property
 * @param year the settlement year
 * @param allocationKeyCode the allocation key the value belongs to
 * @param rentalUnitId the rental unit
 * @param leaseUnitId the lease unit (Vertragsposition), or null for vacancy
 * @param value the consumption value, ≥ 0
 */
public record ConsumptionReadingSummary(
    long id,
    long propertyId,
    int year,
    String allocationKeyCode,
    long rentalUnitId,
    Long leaseUnitId,
    BigDecimal value) {

  /**
   * Validates the reading.
   *
   * @throws IllegalArgumentException if the value is negative
   */
  public ConsumptionReadingSummary {
    Objects.requireNonNull(allocationKeyCode, "allocationKeyCode");
    Objects.requireNonNull(value, "value");
    if (value.signum() < 0) {
      throw new IllegalArgumentException("consumption value must not be negative: " + value);
    }
  }

  /**
   * Returns whether the value belongs to a vacant rental unit.
   *
   * @return true if there is no lease unit
   */
  public boolean isVacancy() {
    return leaseUnitId == null;
  }
}
