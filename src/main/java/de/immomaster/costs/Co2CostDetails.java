package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;

/**
 * The recorded CO2 costs of a property and settlement year (F-35), for the input form.
 *
 * @param id the record ID
 * @param propertyId the property
 * @param year the settlement year
 * @param amount the CO2 costs as recorded
 * @param emissionsKg the CO2 emissions in kg
 * @param version the optimistic-lock version (F-85)
 */
public record Co2CostDetails(
    long id, long propertyId, int year, Money amount, BigDecimal emissionsKg, long version) {}
