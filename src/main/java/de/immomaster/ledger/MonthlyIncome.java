package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.YearMonth;
import java.util.Objects;

/**
 * Income of a property in one month, for the cashflow report and dashboard chart (F-62).
 *
 * @param received payments of the property's leases dated in this month (cash view); unassigned
 *     payments are not included
 * @param due rent charges of this month (base, additional rent, prepayments, incl. corrections,
 *     netted per type; without settlement results and closings)
 * @param paid what payments and credits settled of those charges so far
 */
public record MonthlyIncome(YearMonth month, Money received, Money due, Money paid) {

  public MonthlyIncome {
    Objects.requireNonNull(month, "month");
    Objects.requireNonNull(received, "received");
    Objects.requireNonNull(due, "due");
    Objects.requireNonNull(paid, "paid");
  }

  /** Due minus paid: the part of this month's rent that is still open. */
  public Money open() {
    return due.minus(paid);
  }
}
