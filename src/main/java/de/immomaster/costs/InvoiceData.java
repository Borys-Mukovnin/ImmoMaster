package de.immomaster.costs;

import de.immomaster.common.Money;
import java.time.LocalDate;

/**
 * The editable fields of an invoice (Beleg, F-32), as entered by the clerk. Validation happens in
 * {@link InvoiceService}, so a form can pass its values unchanged.
 *
 * @param invoiceDate the invoice date, required
 * @param invoiceNumber number or reference, optional, at most 100 characters
 * @param serviceFrom first day of the service period (Leistungszeitraum), required
 * @param serviceTo last day of the service period, required, not before {@code serviceFrom}
 * @param amount the amount in euros, required, ≥ 0 (BR-09), whole cents
 * @param settlementYear the settlement year the invoice belongs to; null keeps the stored year on
 *     update and, on create, means the year of {@code serviceTo}, the proposal of E-09
 */
public record InvoiceData(
    LocalDate invoiceDate,
    String invoiceNumber,
    LocalDate serviceFrom,
    LocalDate serviceTo,
    Money amount,
    Integer settlementYear) {}
