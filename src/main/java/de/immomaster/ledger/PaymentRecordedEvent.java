package de.immomaster.ledger;

/**
 * Published after a payment was recorded or (re)assigned (F-21).
 *
 * @param leaseId the lease the payment is assigned to; {@code null} while the payment is open
 */
public record PaymentRecordedEvent(long paymentId, Long leaseId) {}
