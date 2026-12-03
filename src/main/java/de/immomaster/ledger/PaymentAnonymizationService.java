package de.immomaster.ledger;

/**
 * The ledger part of the deletion run for former tenants (F-82, E-11, T-24). The admin module
 * decides who is due and asks the administrator to confirm; this service removes the bank data in
 * the payments of a lease. Persons are anonymized in masterdata, leases in lease.
 */
public interface PaymentAnonymizationService {

  /**
   * Removes payer IBAN and remittance text (Verwendungszweck) of all payments of a lease, also in
   * their change history. Amount, date, designation and lease stay, so balances, settlements and
   * the account statement don't change. Administrators only (spec 3.3.1, deletion run).
   *
   * <p>Does not check whether the lease is due; that is the caller's job. Joins the caller's
   * transaction, so the deletion run can anonymize all or nothing. Calling it again only affects
   * payments that were recorded since.
   *
   * @param leaseId the lease; one without payments, or an unknown one, changes nothing
   * @return the number of payments that still had an IBAN or a remittance text
   */
  int anonymizePayments(long leaseId);
}
