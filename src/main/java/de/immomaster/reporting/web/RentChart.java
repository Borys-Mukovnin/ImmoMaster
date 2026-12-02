package de.immomaster.reporting.web;

import de.immomaster.common.Money;
import de.immomaster.reporting.CashflowMonth;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Geometry and texts of the dashboard card "Warmmiete je Monat – Soll und Ist" (figure 7, F-62):
 * one bar per month for what was paid, a marker line for what was due, and the difference above the
 * bar where less was paid. Rendered as inline SVG by the template, so no JS chart library is
 * needed. The amounts come from the cashflow report as they are; this class only scales them to
 * pixels (coordinates are not money, but are computed with {@link BigDecimal} anyway).
 */
final class RentChart {

  private static final BigDecimal LEFT = BigDecimal.valueOf(56);
  private static final BigDecimal RIGHT = BigDecimal.valueOf(452);
  private static final BigDecimal TOP = BigDecimal.valueOf(24);
  private static final BigDecimal BOTTOM = BigDecimal.valueOf(170);
  private static final BigDecimal BAR_WIDTH = BigDecimal.valueOf(30);
  private static final BigDecimal LINE_OVERHANG = BigDecimal.valueOf(5);
  private static final int TICKS = 5;
  private static final List<BigDecimal> NICE_STEPS =
      List.of(BigDecimal.ONE, BigDecimal.valueOf(2), new BigDecimal("2.5"), BigDecimal.valueOf(5));
  private static final String[] MONTHS = {
    "Jan", "Feb", "Mär", "Apr", "Mai", "Jun", "Jul", "Aug", "Sep", "Okt", "Nov", "Dez"
  };

  private RentChart() {}

  /**
   * One month.
   *
   * @param difference "−625,00 €" if less was paid than due, otherwise {@code null}
   * @param title accessible text of the month, e.g. "Feb 26: Soll 4.160,00 €, Ist 3.535,00 €"
   */
  record Bar(
      String label,
      String x,
      String y,
      String width,
      String height,
      String labelX,
      String dueY,
      String dueX1,
      String dueX2,
      String difference,
      String differenceY,
      String title) {}

  /** A horizontal grid line with its axis label. */
  record Tick(String y, String label) {}

  /**
   * The whole chart.
   *
   * @param empty no rent due and nothing paid in the months: the card shows a hint instead
   * @param totals "Summe: Soll … · Ist …"
   * @param description accessible text with all values, for the SVG's {@code <desc>}
   */
  record Chart(
      boolean empty,
      List<Bar> bars,
      List<Tick> ticks,
      String totals,
      String description,
      String axisX1,
      String axisX2,
      String axisY,
      String axisLabelX) {}

  /**
   * Builds the chart for the given months, oldest first (the dashboard passes the last 6 months up
   * to the reference date).
   */
  static Chart of(List<CashflowMonth> months) {
    Money due = Money.sum(months.stream().map(CashflowMonth::rentDue).toList());
    Money paid = Money.sum(months.stream().map(CashflowMonth::rentPaid).toList());
    String totals = "Summe: Soll " + due.format() + " · Ist " + paid.format();

    BigDecimal max = BigDecimal.ZERO;
    for (CashflowMonth m : months) {
      max = max.max(m.rentDue().amount()).max(m.rentPaid().amount());
    }
    boolean empty =
        months.stream()
            .allMatch(m -> m.rentDue().rounded().isZero() && m.rentPaid().rounded().isZero());
    if (empty || max.signum() <= 0) {
      return new Chart(true, List.of(), List.of(), totals, "", "", "", "", "");
    }

    BigDecimal step = niceStep(max);
    BigDecimal top = step.multiply(BigDecimal.valueOf(TICKS));
    List<Tick> ticks = new ArrayList<>();
    for (int i = 0; i <= TICKS; i++) {
      BigDecimal value = step.multiply(BigDecimal.valueOf(i));
      ticks.add(new Tick(coordinate(y(value, top)), axisLabel(value)));
    }

    BigDecimal slot =
        RIGHT.subtract(LEFT).divide(BigDecimal.valueOf(months.size()), MathContext.DECIMAL64);
    List<Bar> bars = new ArrayList<>();
    List<String> descriptions = new ArrayList<>();
    for (int i = 0; i < months.size(); i++) {
      CashflowMonth m = months.get(i);
      BigDecimal slotStart = LEFT.add(slot.multiply(BigDecimal.valueOf(i)));
      BigDecimal x = slotStart.add(slot.subtract(BAR_WIDTH).divide(BigDecimal.TWO));
      BigDecimal paidY = y(positive(m.rentPaid()), top);
      BigDecimal dueY = y(positive(m.rentDue()), top);
      Money open = m.rentDue().minus(m.rentPaid()).rounded();
      String label = label(m);
      String title = label + ": Soll " + m.rentDue().format() + ", Ist " + m.rentPaid().format();
      descriptions.add(title);
      bars.add(
          new Bar(
              label,
              coordinate(x),
              coordinate(paidY),
              coordinate(BAR_WIDTH),
              coordinate(BOTTOM.subtract(paidY)),
              coordinate(x.add(BAR_WIDTH.divide(BigDecimal.TWO))),
              coordinate(dueY),
              coordinate(x.subtract(LINE_OVERHANG)),
              coordinate(x.add(BAR_WIDTH).add(LINE_OVERHANG)),
              open.isPositive() ? open.negate().format().replace('-', '−') : null,
              coordinate(dueY.min(paidY).subtract(BigDecimal.valueOf(5))),
              title));
    }
    return new Chart(
        false,
        bars,
        ticks,
        totals,
        String.join("; ", descriptions) + ". " + totals + ".",
        coordinate(LEFT),
        coordinate(RIGHT),
        coordinate(BOTTOM),
        coordinate(LEFT.subtract(BigDecimal.valueOf(6))));
  }

  /** The smallest step of 1, 2, 2.5 or 5 × 10^n so that {@value #TICKS} steps cover the maximum. */
  static BigDecimal niceStep(BigDecimal max) {
    BigDecimal raw =
        max.divide(BigDecimal.valueOf(TICKS), MathContext.DECIMAL64).stripTrailingZeros();
    BigDecimal magnitude = BigDecimal.ONE.scaleByPowerOfTen(raw.precision() - raw.scale() - 1);
    for (BigDecimal factor : NICE_STEPS) {
      BigDecimal step = factor.multiply(magnitude);
      if (step.compareTo(raw) >= 0) {
        return step.stripTrailingZeros();
      }
    }
    return BigDecimal.TEN.multiply(magnitude).stripTrailingZeros();
  }

  private static BigDecimal y(BigDecimal value, BigDecimal top) {
    BigDecimal share = value.min(top).divide(top, MathContext.DECIMAL64);
    return BOTTOM.subtract(BOTTOM.subtract(TOP).multiply(share));
  }

  private static BigDecimal positive(Money amount) {
    return amount.amount().max(BigDecimal.ZERO);
  }

  private static String coordinate(BigDecimal value) {
    return value.setScale(1, RoundingMode.HALF_UP).toPlainString();
  }

  private static String axisLabel(BigDecimal value) {
    DecimalFormat format =
        new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    return format.format(value) + " €";
  }

  private static String label(CashflowMonth m) {
    return MONTHS[m.month().getMonthValue() - 1]
        + " "
        + String.format("%02d", m.month().getYear() % 100);
  }
}
