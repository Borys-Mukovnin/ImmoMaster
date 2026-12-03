package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A recorded fuel stock reading (F-33), for the heating page.
 *
 * @param id the reading ID
 * @param propertyId the property
 * @param readingDate the reference date, usually 31.12.
 * @param quantity the stock quantity
 * @param capacity the tank capacity, may be null
 * @param determinationMethod how the stock was determined, may be null
 * @param stockValue the hand-entered value of the first opening stock, null for all others
 */
public record FuelStockReadingDetails(
    long id,
    long propertyId,
    LocalDate readingDate,
    BigDecimal quantity,
    BigDecimal capacity,
    String determinationMethod,
    Money stockValue) {}
