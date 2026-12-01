package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Settlement result of one lease to book into the ledger on release (F-25). See {@link
 * LedgerService#bookSettlementResult(SettlementBooking)} for idempotency and re-release.
 *
 * @param settlementPeriodId the released settlement period
 * @param letterVersion version of the settlement letter, starting at 1 (F-46)
 * @param balance settlement balance with the sign of R-11 ({@code > 0} credit for the tenant,
 *     {@code < 0} amount due), already rounded to cents as printed in the letter (R-12). It is the
 *     total for this period and lease; the ledger books the difference to what is already booked
 * @param dueDate due date of the receivable or credit note
 */
public record SettlementBooking(
    long leaseId, long settlementPeriodId, int letterVersion, Money balance, LocalDate dueDate) {

  public SettlementBooking {
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(dueDate, "dueDate");
    if (leaseId <= 0 || settlementPeriodId <= 0) {
      throw new IllegalArgumentException("leaseId and settlementPeriodId must be positive");
    }
    if (letterVersion < 1) {
      throw new IllegalArgumentException("letterVersion must be >= 1, was " + letterVersion);
    }
    if (!balance.equals(balance.rounded())) {
      throw new IllegalArgumentException("balance must be rounded to cents (R-12), was " + balance);
    }
  }

  /** Whether the tenant gets money back (Guthaben). */
  public boolean isCredit() {
    return balance.isPositive();
  }

  /**
   * The balance in the ledger's charge sign: positive = the tenant owes it (receivable), negative =
   * credit note. This is the R-11 balance negated.
   */
  public Money chargeAmount() {
    return balance.negate();
  }
}
