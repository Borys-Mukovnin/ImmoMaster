package de.immomaster.masterdata;

import java.math.BigDecimal;

/**
 * Heating settings of a property (F-01) for the heating and CO2 costs (F-34, F-35, E-06).
 *
 * @param propertyId the property
 * @param heatingConsumptionShare consumption share v of the heating costs in percent, 50–70 (BR-07)
 * @param baseCostAllocationKey key for the base costs
 * @param heatingType kind of heating as entered, {@code null} if not recorded
 * @param fuelType fuel as entered, {@code null} if not recorded
 */
public record HeatingSettings(
    Long propertyId,
    BigDecimal heatingConsumptionShare,
    BaseCostAllocationKey baseCostAllocationKey,
    String heatingType,
    String fuelType) {}
