package de.immomaster.reporting;

import de.immomaster.common.Money;
import java.time.YearMonth;
import java.util.Objects;

/**
 * One month of the cashflow report (F-62). All amounts are exact sums as booked, not rounded.
 *
 * @param income payments of the property's leases dated in this month (cash view); unassigned
 *     payments are not included
 * @param expenses invoices of the property dated in this month (invoice date); credit notes are
 *     negative
 * @param rentDue rent charged for this month (base, additional rent, prepayments, incl.
 *     corrections)
 * @param rentPaid payments allocated to the rent of this month so far
 * @param unassigned payments of this month that belong to no lease yet ("nicht zugeordnet"); they
 *     are in no other figure, also not in {@link #income()}
 */
public record CashflowMonth(
    YearMonth month,
    Money income,
    Money expenses,
    Money rentDue,
    Money rentPaid,
    Money unassigned) {

  public CashflowMonth {
    Objects.requireNonNull(month, "month");
    Objects.requireNonNull(income, "income");
    Objects.requireNonNull(expenses, "expenses");
    Objects.requireNonNull(rentDue, "rentDue");
    Objects.requireNonNull(rentPaid, "rentPaid");
    Objects.requireNonNull(unassigned, "unassigned");
  }

  /** Income minus expenses. */
  public Money net() {
    return income.minus(expenses);
  }
}
