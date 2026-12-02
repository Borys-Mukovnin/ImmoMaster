package de.immomaster.reporting.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.CashflowMonth;
import de.immomaster.reporting.CashflowReport;
import de.immomaster.reporting.CashflowService;
import de.immomaster.reporting.internal.query.CashflowQueries;
import java.time.Month;
import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class CashflowServiceImpl implements CashflowService {

  private final LedgerService ledger;
  private final PropertyService properties;
  private final CashflowQueries queries;

  CashflowServiceImpl(LedgerService ledger, PropertyService properties, CashflowQueries queries) {
    this.ledger = ledger;
    this.properties = properties;
    this.queries = queries;
  }

  @Override
  public CashflowReport report(Long propertyId, Year year) {
    // "All" = active properties, the same scope as the expenses query (PropertyScope).
    List<Long> propertyIds =
        propertyId != null
            ? List.of(propertyId)
            : properties.findActive().stream().map(PropertySummary::id).toList();
    List<List<MonthlyIncome>> incomes = new ArrayList<>();
    for (Long id : propertyIds) {
      incomes.add(ledger.incomeByMonth(id, year));
    }
    return compute(
        propertyId,
        year,
        incomes,
        queries.expensesByMonth(propertyId, year),
        ledger.unassignedPaymentsByMonth(year));
  }

  /**
   * Pure calculation, separate from the ledger and the queries so it can be tested with plain
   * values.
   *
   * @param incomes the ledger's 12 months per property in scope
   * @param expenses invoice sums per month; missing months are zero
   * @param unassigned the ledger's 12 unassigned amounts, January to December
   */
  static CashflowReport compute(
      Long propertyId,
      Year year,
      List<List<MonthlyIncome>> incomes,
      Map<Month, Money> expenses,
      List<Money> unassigned) {
    incomes.forEach(property -> requireTwelve(property.size(), "income"));
    requireTwelve(unassigned.size(), "unassigned payments");
    List<CashflowMonth> months = new ArrayList<>(12);
    for (Month month : Month.values()) {
      int index = month.ordinal();
      Money income = Money.ZERO;
      Money due = Money.ZERO;
      Money paid = Money.ZERO;
      for (List<MonthlyIncome> property : incomes) {
        MonthlyIncome m = property.get(index);
        income = income.plus(m.received());
        due = due.plus(m.due());
        paid = paid.plus(m.paid());
      }
      months.add(
          new CashflowMonth(
              year.atMonth(month),
              income,
              expenses.getOrDefault(month, Money.ZERO),
              due,
              paid,
              unassigned.get(index)));
    }
    return new CashflowReport(propertyId, year, months);
  }

  private static void requireTwelve(int size, String what) {
    if (size != 12) {
      throw new IllegalStateException("Ledger returned " + size + " months of " + what);
    }
  }
}
