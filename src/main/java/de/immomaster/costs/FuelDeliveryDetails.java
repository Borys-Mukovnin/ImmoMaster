package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A recorded fuel delivery (F-33), for the heating page.
 *
 * @param id the delivery ID
 * @param propertyId the property
 * @param deliveryDate the delivery date
 * @param supplier the supplier, may be null
 * @param quantity the delivered quantity
 * @param unit the unit, e.g. "kg" or "l"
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
