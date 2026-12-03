package de.immomaster.lease;

/**
 * Published when the deletion run has anonymized a lease (F-82, E-11). Modules that hold personal
 * data linked to the lease remove it; the ledger does so for payer IBAN and remittance text.
 *
 * <p>Only the ID: the event is stored in the event registry, which must not keep personal data.
 *
 * @param leaseId the anonymized lease
 */
public record LeaseAnonymizedEvent(long leaseId) {}
