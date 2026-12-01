package de.immomaster.costs;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

/** Expenses for the cashflow report (F-62): invoice amounts per month by invoice date. */
public interface CashflowQuery {

  /**
   * Sums the invoice amounts of a property per calendar month of the invoice date.
   *
   * @param propertyId the property
   * @param period a closed period, e.g. a calendar year
   * @return one entry per month of the period in chronological order, 0 € for months without
   *     invoices
   */
  List<MonthlyExpense> expensesPerMonth(long propertyId, DateRange period);

  /**
   * Expenses of one month.
   *
   * @param month the month
   * @param amount the sum of invoice amounts in that month
   */
  record MonthlyExpense(YearMonth month, Money amount) {

    /** Validates the entry. */
    public MonthlyExpense {
      Objects.requireNonNull(month, "month");
      Objects.requireNonNull(amount, "amount");
    }
  }
}
