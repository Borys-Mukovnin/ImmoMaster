package de.immomaster.ledger.internal;

/**
 * A lease the system suggests for a payment (F-21, UC-07 step 2).
 *
 * @param reason why: the lease number in the remittance information, or the payer IBAN of a party
 */
public record LeaseSuggestion(long leaseId, String leaseNumber, Long propertyId, Reason reason) {

  /** How the lease was found. */
  public enum Reason {
    LEASE_NUMBER,
    IBAN
  }
}
