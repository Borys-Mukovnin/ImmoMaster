package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import java.time.Month;
import java.time.Year;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-62 cashflow report against invoices in the database ({@code
 * reporting/cashflow-invoices-2026.sql}). The ledger is mocked: its API is still a stub (#15) and
 * its income figures are the ledger's responsibility. Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/cashflow-invoices-2026.sql")
class CashflowIntegrationTests {

  private static final Year YEAR = Year.of(2026);
  private static final long NORTH = 9501;
  private static final long SOUTH = 9502;
  private static final long SOLD = 9503;

  @Autowired CashflowService cashflow;
  @MockitoBean LedgerService ledger;

  @BeforeEach
  void setUp() {
    when(ledger.incomeByMonth(anyLong(), any())).thenReturn(income(Month.JANUARY, "0"));
    when(ledger.unassignedPaymentsByMonth(any())).thenReturn(Collections.nCopies(12, Money.ZERO));
  }

  @Test
  @DisplayName("F-62: invoices count in the month of their invoice date, also at month boundaries")
  void invoicesByInvoiceDate() {
    CashflowReport report = cashflow.report(NORTH, YEAR);

    assertThat(expenses(report))
        .containsExactly(
            Money.of("110.10"), // 31.01. and the 2025 cost item's invoice of 10.01.
            Money.of("150.15"), // 01.02. minus the credit note
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO,
            Money.ZERO);
    assertThat(report.expenses())
        .as("31.12.2025 and 01.01.2027 are outside")
        .isEqualTo(Money.of("260.25"));
  }

  @Test
  @DisplayName("F-62: 'all properties' sums the active properties; a deactivated one is left out")
  void allActiveProperties() {
    when(ledger.incomeByMonth(eq(NORTH), any())).thenReturn(income(Month.FEBRUARY, "1000"));
    when(ledger.incomeByMonth(eq(SOUTH), any())).thenReturn(income(Month.FEBRUARY, "800"));

    CashflowReport report = cashflow.report(null, YEAR);

    assertThat(report.propertyId()).isNull();
    assertThat(report.months().get(1).expenses()).isEqualTo(Money.of("450.15"));
    assertThat(report.months().get(1).income()).isEqualTo(Money.of("1800"));
    assertThat(report.months().get(2).expenses()).as("sold property").isEqualTo(Money.ZERO);
    verify(ledger, never()).incomeByMonth(eq(SOLD), any());
  }

  @Test
  @DisplayName("F-62: property filter: a chosen property only shows its own invoices and income")
  void propertyFilter() {
    when(ledger.incomeByMonth(SOLD, YEAR)).thenReturn(income(Month.MARCH, "250"));

    CashflowReport report = cashflow.report(SOLD, YEAR);

    assertThat(report.expenses()).isEqualTo(Money.of("400"));
    assertThat(report.months().get(2).net()).isEqualTo(Money.of("-150"));
    verify(ledger, never()).incomeByMonth(eq(NORTH), any());
  }

  @Test
  @DisplayName("F-62: unassigned payments are not income of a property")
  void unassignedPaymentsSeparate() {
    List<Money> unassigned = new ArrayList<>(Collections.nCopies(12, Money.ZERO));
    unassigned.set(0, Money.of("625"));
    when(ledger.unassignedPaymentsByMonth(YEAR)).thenReturn(unassigned);

    CashflowReport report = cashflow.report(NORTH, YEAR);

    assertThat(report.income()).isEqualTo(Money.ZERO);
    assertThat(report.unassigned()).isEqualTo(Money.of("625"));
  }

  private static List<Money> expenses(CashflowReport report) {
    return report.months().stream().map(CashflowMonth::expenses).toList();
  }

  /** The ledger's 12 months with the amount received, due and paid in one month. */
  private static List<MonthlyIncome> income(Month month, String amount) {
    List<MonthlyIncome> result = new ArrayList<>();
    for (Month m : Month.values()) {
      Money value = m == month ? Money.of(amount) : Money.ZERO;
      result.add(new MonthlyIncome(YEAR.atMonth(m), value, value, value));
    }
    return result;
  }
}
