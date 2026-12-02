package de.immomaster.reporting.web;

import de.immomaster.common.Money;
import de.immomaster.reporting.CashflowMonth;
import de.immomaster.reporting.CashflowReport;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Turns the cashflow report into German display rows (amounts with 2 decimals and €) and into the
 * CSV export (F-62). Sums are rounded only here, for output.
 */
final class CashflowView {

  static final String UNASSIGNED_LABEL =
      "Zahlungen ohne Zuordnung (alle Liegenschaften, in keiner Summe enthalten)";

  private CashflowView() {}

  /** One table row: a month or the year's totals. */
  record Row(
      String label,
      String income,
      String expenses,
      String net,
      String rentDue,
      String rentPaid,
      String rentOpen,
      boolean negative) {}

  /** The 12 month rows, January to December. */
  static List<Row> months(CashflowReport report) {
    return report.months().stream()
        .map(m -> row(monthName(m), m.income(), m.expenses(), m.net(), m.rentDue(), m.rentPaid()))
        .toList();
  }

  /** The totals row of the year. */
  static Row totals(CashflowReport report) {
    return row(
        "Summe " + report.year(),
        report.income(),
        report.expenses(),
        report.net(),
        report.rentDue(),
        report.rentPaid());
  }

  /** The report as CSV: {@code ;}-separated, German decimal comma, CRLF; without BOM. */
  static String csv(CashflowReport report, String scopeName) {
    List<String[]> rows = new ArrayList<>();
    rows.add(new String[] {"Liegenschaft", DashboardView.csvText(scopeName)});
    rows.add(new String[] {"Jahr", report.year().toString()});
    rows.add(
        new String[] {
          "Monat", "Einnahmen", "Ausgaben", "Saldo", "Soll Mieten", "Ist Mieten", "Offen Mieten"
        });
    for (CashflowMonth m : report.months()) {
      rows.add(
          new String[] {
            monthName(m),
            DashboardView.plain(m.income()),
            DashboardView.plain(m.expenses()),
            DashboardView.plain(m.net()),
            DashboardView.plain(m.rentDue()),
            DashboardView.plain(m.rentPaid()),
            DashboardView.plain(m.rentDue().minus(m.rentPaid()))
          });
    }
    rows.add(
        new String[] {
          "Summe",
          DashboardView.plain(report.income()),
          DashboardView.plain(report.expenses()),
          DashboardView.plain(report.net()),
          DashboardView.plain(report.rentDue()),
          DashboardView.plain(report.rentPaid()),
          DashboardView.plain(report.rentOpen())
        });
    rows.add(new String[] {UNASSIGNED_LABEL, DashboardView.plain(report.unassigned())});

    StringBuilder out = new StringBuilder();
    for (String[] row : rows) {
      for (int i = 0; i < row.length; i++) {
        if (i > 0) {
          out.append(';');
        }
        out.append(DashboardView.csvField(row[i]));
      }
      out.append("\r\n");
    }
    return out.toString();
  }

  private static Row row(
      String label, Money income, Money expenses, Money net, Money rentDue, Money rentPaid) {
    return new Row(
        label,
        income.format(),
        expenses.format(),
        net.format(),
        rentDue.format(),
        rentPaid.format(),
        rentDue.minus(rentPaid).format(),
        net.rounded().isNegative());
  }

  private static String monthName(CashflowMonth m) {
    return m.month().getMonth().getDisplayName(TextStyle.FULL, Locale.GERMANY);
  }
}
