package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A recorded fuel delivery (F-33), for the list and the edit form.
 *
 * @param id the delivery
 * @param propertyId the property
 * @param deliveryDate the delivery date
 * @param supplier the supplier, may be null
 * @param quantity the delivered quantity
 * @param unit the unit, e.g. "kg"
 * @param amount the invoice amount
 * @param version the optimistic-lock version (F-85)
 */
public record FuelDeliveryDetails(
    long id,
    long propertyId,
    LocalDate deliveryDate,
    String supplier,
    BigDecimal quantity,
    String unit,
    Money amount,
    long version) {}
