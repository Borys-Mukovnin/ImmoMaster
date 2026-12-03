package de.immomaster.costs;

import java.math.BigDecimal;

/**
 * One consumption value of a form submit (F-36).
 *
 * @param rentalUnitId the rental unit
 * @param leaseUnitId the lease unit, or null for the vacancy of the rental unit
 * @param value the value (at least 0), or null to remove the stored value
 */
public record ConsumptionReadingData(long rentalUnitId, Long leaseUnitId, BigDecimal value) {}
