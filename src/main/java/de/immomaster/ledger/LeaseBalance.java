package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.util.Objects;

/**
 * Account balance of one lease at a reference date (F-23, R-14).
 *
 * @param due sum of all charges due on or before the reference date
 * @param paid sum of the lease's payments dated on or before the reference date, allocated or not
 * @param arrears R-14: due charges minus the payments allocated to them; never negative
 */
public record LeaseBalance(long leaseId, Money due, Money paid, Money arrears) {

  public LeaseBalance {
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
