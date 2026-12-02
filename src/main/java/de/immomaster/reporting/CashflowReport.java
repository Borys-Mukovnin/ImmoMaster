package de.immomaster.reporting;

import de.immomaster.common.Money;
import java.time.Year;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Cashflow report of one property or all active properties for a year (F-62): income and expenses
 * per month, and the year's rent due vs paid. Totals are exact sums; round only for display.
 *
 * @param propertyId the property, {@code null} for all active properties
 * @param months exactly 12 months, January to December
 */
public record CashflowReport(Long propertyId, Year year, List<CashflowMonth> months) {

  public CashflowReport {
    Objects.requireNonNull(year, "year");
    months = List.copyOf(months);
    if (months.size() != 12) {
      throw new IllegalArgumentException("A cashflow report has 12 months, got " + months.size());
    }
  }

  /** Income of the year (payments of the property's leases). */
  public Money income() {
    return total(CashflowMonth::income);
  }

  /** Expenses of the year (invoices). */
  public Money expenses() {
    return total(CashflowMonth::expenses);
  }

  /** Income minus expenses of the year. */
  public Money net() {
    return income().minus(expenses());
  }

  /** Rent due in the year (Jahres-Soll). */
  public Money rentDue() {
    return total(CashflowMonth::rentDue);
  }

  /** Rent of the year paid so far (Jahres-Ist). */
  public Money rentPaid() {
    return total(CashflowMonth::rentPaid);
  }

  /** Rent of the year that is still open: due minus paid. */
  public Money rentOpen() {
    return rentDue().minus(rentPaid());
  }

  /** Payments of the year that belong to no lease yet; they are in no other total. */
  public Money unassigned() {
    return total(CashflowMonth::unassigned);
  }

  private Money total(Function<CashflowMonth, Money> figure) {
    return Money.sum(months.stream().map(figure).toList());
  }
}
