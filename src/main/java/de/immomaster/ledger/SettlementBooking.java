package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Settlement result of one lease to book into the ledger on release (F-25).
 *
 * <p>Bookings are idempotent per (settlement period, lease, letter version). When a reopened period
 * is released again with a new letter version, the ledger books only the difference to what is
 * already booked for that settlement period and lease (as a CORRECTION charge).
 *
 * @param settlementPeriodId the released settlement period
 * @param letterVersion version of the settlement letter, starting at 1 (F-46)
 * @param balance settlement balance with the sign of R-11: {@code > 0} credit for the tenant
 *     (booked as credit note), {@code < 0} amount due (booked as receivable), {@code 0} nothing
 * @param dueDate due date of the receivable or credit note
 */
public record SettlementBooking(
    long leaseId, long settlementPeriodId, int letterVersion, Money balance, LocalDate dueDate) {

  public SettlementBooking {
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(dueDate, "dueDate");
    if (letterVersion < 1) {
      throw new IllegalArgumentException("letterVersion must be >= 1, was " + letterVersion);
    }
  }

  /** Whether the tenant gets money back (Guthaben). */
  public boolean isCredit() {
    return balance.isPositive();
  }

  /**
   * Amount of the SETTLEMENT_BALANCE charge in the ledger's sign convention: positive = the tenant
   * owes it (receivable), negative = credit note. This is the R-11 balance negated.
   */
  public Money chargeAmount() {
    return balance.negate();
  }
}
