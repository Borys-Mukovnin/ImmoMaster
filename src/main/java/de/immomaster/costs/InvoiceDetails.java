package de.immomaster.costs;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;

/**
 * An invoice for editing (F-32). The settlement year is the year of the cost item the invoice
 * belongs to (E-09).
 *
 * @param id the invoice
 * @param costItemId the cost item it belongs to
 * @param propertyId the property of the cost item
 * @param settlementYear the settlement year, i.e. the cost item's year
 * @param invoiceDate the invoice date
 * @param invoiceNumber number or reference, may be null
 * @param servicePeriod the service period, a closed range
 * @param amount the amount in euros
 * @param version the version for optimistic locking (F-85)
 */
public record InvoiceDetails(
    long id,
    long costItemId,
    long propertyId,
    int settlementYear,
    LocalDate invoiceDate,
    String invoiceNumber,
    DateRange servicePeriod,
    Money amount,
    long version) {}
