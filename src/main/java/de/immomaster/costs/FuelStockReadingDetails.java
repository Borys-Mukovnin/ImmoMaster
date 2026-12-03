package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A recorded fuel stock reading (F-33), for the list and the edit form.
 *
 * @param id the reading
 * @param propertyId the property
 * @param readingDate the reference date
 * @param quantity the stock quantity
 * @param capacity the storage capacity, may be null
 * @param determinationMethod how the stock was determined, may be null
 * @param value the value entered by hand, may be null
 * @param firstOpeningStock whether this is the property's first reading on 31.12., the only one
 *     whose value is entered by hand
 * @param version the optimistic-lock version (F-85)
 */
public record FuelStockReadingDetails(
    long id,
    long propertyId,
    LocalDate readingDate,
    BigDecimal quantity,
    BigDecimal capacity,
    String determinationMethod,
    Money value,
    boolean firstOpeningStock,
    long version) {}
