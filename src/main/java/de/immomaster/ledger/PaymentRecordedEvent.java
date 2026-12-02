package de.immomaster.ledger;

/**
 * Published after a payment was recorded, (re)assigned or its designation changed (F-21, F-22).
 *
 * @param leaseId the lease the payment is assigned to; {@code null} while the payment is open
 */
public record PaymentRecordedEvent(long paymentId, Long leaseId) {}
