package de.immomaster.ledger;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Settlement result of one lease to book into the ledger on release (F-25). See {@link
 * LedgerService#bookSettlementResult(SettlementBooking)} for idempotency, re-release and the
 * closing of open prepayments (E-02).
 *
 * @param settlementPeriodId the released settlement period
 * @param releaseNumber number of this release of the period, starting at 1 and increased by every
 *     re-release after a reopen (F-46). It is the idempotency key: UC-10 books at release (step 5),
 *     before any letter exists, and all letters of one release carry the same number
 * @param period the settlement period's date range (closed); the ledger closes the open prepayment
 *     charges of the months that overlap it
 * @param balance settlement balance with the sign of R-11 ({@code > 0} credit for the tenant,
 *     {@code < 0} amount due), already rounded to cents as printed in the letter (R-12). It is the
 *     total for this period and lease; the ledger books the difference to what is already booked
 * @param dueDate due date of the receivable or credit note
 */
public record SettlementBooking(
    long leaseId,
    long settlementPeriodId,
    int releaseNumber,
    DateRange period,
    Money balance,
    LocalDate dueDate) {

  public SettlementBooking {
    Objects.requireNonNull(period, "period");
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(dueDate, "dueDate");
    if (leaseId <= 0 || settlementPeriodId <= 0) {
      throw new IllegalArgumentException("leaseId and settlementPeriodId must be positive");
    }
    if (releaseNumber < 1) {
      throw new IllegalArgumentException("releaseNumber must be >= 1, was " + releaseNumber);
    }
    if (period.isOpen()) {
      throw new IllegalArgumentException("settlement period needs an end date");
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
