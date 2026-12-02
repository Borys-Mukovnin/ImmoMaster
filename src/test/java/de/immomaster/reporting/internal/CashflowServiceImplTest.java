package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.common.Money;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.CashflowMonth;
import de.immomaster.reporting.CashflowReport;
import de.immomaster.reporting.internal.query.CashflowQueries;
import java.time.Month;
import java.time.Year;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CashflowServiceImplTest {

  private static final Year YEAR = Year.of(2026);
  private static final Address ADDRESS = new Address("Teststraße", "1", "42651", "Solingen");

  @Test
  @DisplayName("F-62: income, rent due and paid add up over the properties; expenses per month")
  void sumsPropertiesPerMonth() {
    List<MonthlyIncome> first = income(Month.JANUARY, "1000", "1200", "1000");
    List<MonthlyIncome> second = income(Month.JANUARY, "500", "500", "450");

    CashflowReport report =
        CashflowServiceImpl.compute(
            null,
            YEAR,
            List.of(first, second),
            Map.of(Month.JANUARY, Money.of("300"), Month.MARCH, Money.of("-20")),
            zeros());

    CashflowMonth january = report.months().getFirst();
    assertThat(january.month()).isEqualTo(YEAR.atMonth(Month.JANUARY));
    assertThat(january.income()).isEqualTo(Money.of("1500"));
    assertThat(january.expenses()).isEqualTo(Money.of("300"));
    assertThat(january.net()).isEqualTo(Money.of("1200"));
    assertThat(january.rentDue()).isEqualTo(Money.of("1700"));
    assertThat(january.rentPaid()).isEqualTo(Money.of("1450"));
    assertThat(report.months().get(1).expenses())
        .as("month without invoices")
        .isEqualTo(Money.ZERO);
    assertThat(report.months().get(2).net()).as("credit note").isEqualTo(Money.of("20"));
    assertThat(report.months()).hasSize(12);
  }

  @Test
  @DisplayName("F-62: yearly totals: due vs paid of the rents, open rent and net")
  void yearlyTotals() {
    List<MonthlyIncome> property = new ArrayList<>();
    for (Month month : Month.values()) {
      boolean december = month == Month.DECEMBER;
      property.add(
          new MonthlyIncome(
              YEAR.atMonth(month),
              Money.of(december ? "0" : "4200"),
              Money.of("4200"),
              Money.of(december ? "0" : "4200")));
    }

    CashflowReport report =
        CashflowServiceImpl.compute(
            9001L, YEAR, List.of(property), Map.of(Month.JUNE, Money.of("12600")), zeros());

    assertThat(report.rentDue()).isEqualTo(Money.of("50400"));
    assertThat(report.rentPaid()).isEqualTo(Money.of("46200"));
    assertThat(report.rentOpen()).isEqualTo(Money.of("4200"));
    assertThat(report.income()).isEqualTo(Money.of("46200"));
    assertThat(report.expenses()).isEqualTo(Money.of("12600"));
    assertThat(report.net()).isEqualTo(Money.of("33600"));
  }

  @Test
  @DisplayName("F-62: unassigned payments are reported separately and are not income")
  void unassignedPaymentsAreNotIncome() {
    List<Money> unassigned = new ArrayList<>(zeros());
    unassigned.set(1, Money.of("625"));

    CashflowReport report =
        CashflowServiceImpl.compute(
            9001L, YEAR, List.of(income(Month.FEBRUARY, "100", "0", "0")), Map.of(), unassigned);

    assertThat(report.months().get(1).unassigned()).isEqualTo(Money.of("625"));
    assertThat(report.months().get(1).income()).isEqualTo(Money.of("100"));
    assertThat(report.income()).isEqualTo(Money.of("100"));
    assertThat(report.net()).isEqualTo(Money.of("100"));
    assertThat(report.unassigned()).isEqualTo(Money.of("625"));
  }

  @Test
  @DisplayName("F-62: sums are not rounded before output (R-12)")
  void sumsAreExact() {
    Map<Month, Money> expenses = new EnumMap<>(Month.class);
    for (Month month : Month.values()) {
      expenses.put(month, Money.of("0.004"));
    }

    CashflowReport report = CashflowServiceImpl.compute(null, YEAR, List.of(), expenses, zeros());

    // Rounding each month first would give 0,00 €.
    assertThat(report.months().getFirst().expenses().format()).isEqualTo("0,00 €");
    assertThat(report.expenses().amount()).isEqualByComparingTo("0.048");
    assertThat(report.expenses().format()).isEqualTo("0,05 €");
  }

  @Test
  @DisplayName("F-62: no property in scope gives a report with zeros")
  void noProperties() {
    CashflowReport report = CashflowServiceImpl.compute(null, YEAR, List.of(), Map.of(), zeros());

    assertThat(report.months()).hasSize(12).allSatisfy(m -> assertThat(m.net().isZero()).isTrue());
    assertThat(report.rentDue()).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-62: a ledger answer without 12 months is rejected, not silently misaligned")
  void rejectsIncompleteLedgerAnswer() {
    List<MonthlyIncome> eleven = income(Month.JANUARY, "1", "1", "1").subList(0, 11);

    assertThatThrownBy(
            () -> CashflowServiceImpl.compute(1L, YEAR, List.of(eleven), Map.of(), zeros()))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> CashflowServiceImpl.compute(1L, YEAR, List.of(), Map.of(), List.of(Money.ZERO)))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("F-62: 'all properties' asks the ledger for each active property only")
  void allPropertiesUsesActiveProperties() {
    LedgerService ledger = mock(LedgerService.class);
    PropertyService properties = mock(PropertyService.class);
    CashflowQueries queries = mock(CashflowQueries.class);
    when(properties.findActive())
        .thenReturn(
            List.of(
                new PropertySummary(1L, "A", ADDRESS, true),
                new PropertySummary(2L, "B", ADDRESS, true)));
    when(ledger.incomeByMonth(anyLong(), any())).thenReturn(income(Month.MAY, "10", "10", "10"));
    when(ledger.unassignedPaymentsByMonth(YEAR)).thenReturn(zeros());
    when(queries.expensesByMonth(isNull(), any())).thenReturn(Map.of());

    CashflowReport report = new CashflowServiceImpl(ledger, properties, queries).report(null, YEAR);

    assertThat(report.months().get(4).income()).isEqualTo(Money.of("20"));
    verify(ledger).incomeByMonth(1L, YEAR);
    verify(ledger).incomeByMonth(2L, YEAR);
  }

  @Test
  @DisplayName("F-62: one chosen property is reported even if it is deactivated")
  void singlePropertyUsesOnlyThatProperty() {
    LedgerService ledger = mock(LedgerService.class);
    PropertyService properties = mock(PropertyService.class);
    CashflowQueries queries = mock(CashflowQueries.class);
    when(ledger.incomeByMonth(7L, YEAR)).thenReturn(income(Month.MAY, "10", "10", "10"));
    when(ledger.unassignedPaymentsByMonth(YEAR)).thenReturn(zeros());
    when(queries.expensesByMonth(7L, YEAR)).thenReturn(Map.of(Month.MAY, Money.of("4")));

    CashflowReport report = new CashflowServiceImpl(ledger, properties, queries).report(7L, YEAR);

    assertThat(report.propertyId()).isEqualTo(7L);
    assertThat(report.months().get(4).net()).isEqualTo(Money.of("6"));
    verify(properties, never()).findActive();
  }

  /** 12 months with zeros except the given month. */
  private static List<MonthlyIncome> income(Month month, String received, String due, String paid) {
    List<MonthlyIncome> result = new ArrayList<>();
    for (Month m : Month.values()) {
      result.add(
          m == month
              ? new MonthlyIncome(
                  YEAR.atMonth(m), Money.of(received), Money.of(due), Money.of(paid))
              : new MonthlyIncome(YEAR.atMonth(m), Money.ZERO, Money.ZERO, Money.ZERO));
    }
    return result;
  }

  private static List<Money> zeros() {
    return Collections.nCopies(12, Money.ZERO);
  }
}
