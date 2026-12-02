package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Account balance of one lease at a reference date (F-23, R-14).
 *
 * @param due net sum of all charges due on or before the reference date (credit notes reduce it)
 * @param paid sum of the lease's payments dated on or before the reference date, allocated or not
 * @param arrears R-14: what is due and not settled by payments or credits; never negative. Equals
 *     {@link Arrears#total()} for the same lease and date
 */
public record LeaseBalance(
    long leaseId, LocalDate referenceDate, Money due, Money paid, Money arrears) {

  public LeaseBalance {
    Objects.requireNonNull(referenceDate, "referenceDate");
    Objects.requireNonNull(due, "due");
    Objects.requireNonNull(paid, "paid");
    Objects.requireNonNull(arrears, "arrears");
    if (arrears.isNegative()) {
      throw new IllegalArgumentException("arrears must not be negative, was " + arrears);
    }
  }

  /** Paid minus due: positive = credit (Guthaben), negative = the tenant owes money. */
  public Money balance() {
    return paid.minus(due);
  }
}
