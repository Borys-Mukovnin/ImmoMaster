package de.immomaster.settlement;

import de.immomaster.common.Money;
import java.util.Objects;

/**
 * The letter state of one party of a released period (UC-10 step 6).
 *
 * @param leaseId the party's lease
 * @param leaseNumber the lease number
 * @param recipient the names of the letter's recipients in one line
 * @param units the codes of the rented units, e.g. "EG_R"
 * @param balance the party's result: positive is a credit, negative an amount due
 * @param letterVersion the version of the stored letter, or null if none exists
 * @param current whether the stored letter belongs to the current release
 * @param archived whether a tenant named in the letter is anonymized, so that only administrators
 *     may open it
 */
public record SettlementLetterStatus(
    long leaseId,
    String leaseNumber,
    String recipient,
    String units,
    Money balance,
    Integer letterVersion,
    boolean current,
    boolean archived) {

  /** Checks for nulls. */
  public SettlementLetterStatus {
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    Objects.requireNonNull(recipient, "recipient");
    Objects.requireNonNull(units, "units");
    Objects.requireNonNull(balance, "balance");
  }
}
