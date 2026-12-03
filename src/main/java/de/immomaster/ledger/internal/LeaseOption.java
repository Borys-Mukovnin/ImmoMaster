package de.immomaster.ledger.internal;

import java.time.LocalDate;

/**
 * A lease the clerk can choose for a payment (UC-07 step 2), with what is needed to recognise it.
 *
 * @param tenants names of the parties on the payment date, or of all parties if there are none then
 * @param property name of the property, empty if the lease has no unit
 * @param startDate first day of the lease
 * @param endDate last day, {@code null} = open-ended
 * @param reason why the system suggests it, {@code null} if the clerk searched for it
 */
public record LeaseOption(
    long leaseId,
    String leaseNumber,
    String tenants,
    String property,
    LocalDate startDate,
    LocalDate endDate,
    LeaseSuggestion.Reason reason) {}
