package de.immomaster.reporting.web;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.reporting.CashflowMonth;
import de.immomaster.reporting.web.RentChart.Bar;
import de.immomaster.reporting.web.RentChart.Chart;
import de.immomaster.reporting.web.RentChart.Tick;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RentChartTest {

  private static final YearMonth SEPTEMBER_2025 = YearMonth.of(2025, 9);

  @Test
  @DisplayName("F-62: figure 7: 6 bars Sep 25 to Feb 26 with heights scaled to a 0-5,000 € axis")
  void figure7Bars() {
    Chart chart = RentChart.of(figure7());

    assertThat(chart.empty()).isFalse();
    assertThat(chart.bars())
        .extracting(Bar::label)
        .containsExactly("Sep 25", "Okt 25", "Nov 25", "Dez 25", "Jan 26", "Feb 26");
    // Plot height 146 px for 5,000 €: 4,160 € -> 121.5 px, 3,535 € -> 103.2 px.
    assertThat(chart.bars())
        .extracting(Bar::height)
        .containsExactly("121.5", "121.5", "121.5", "121.5", "103.2", "103.2");
    assertThat(chart.bars()).extracting(Bar::y).containsOnly("48.5", "66.8");
    assertThat(chart.bars()).extracting(Bar::dueY).containsOnly("48.5");
    assertThat(chart.ticks())
        .extracting(Tick::label)
        .containsExactly("0 €", "1.000 €", "2.000 €", "3.000 €", "4.000 €", "5.000 €");
  }

  @Test
  @DisplayName("F-62: figure 7: difference label only where less was paid than due")
  void differenceLabels() {
    Chart chart = RentChart.of(figure7());

    assertThat(chart.bars())
        .extracting(Bar::difference)
        .containsExactly(null, null, null, null, "−625,00 €", "−625,00 €");
  }

  @Test
  @DisplayName("F-62: figure 7: legend totals 'Summe: Soll 24.960 € · Ist 23.710 €'")
  void totals() {
    assertThat(RentChart.of(figure7()).totals())
        .isEqualTo("Summe: Soll 24.960,00 € · Ist 23.710,00 €");
  }

  @Test
  @DisplayName("F-62/3.5: the values are readable without the chart (accessible description)")
  void accessibleDescription() {
    Chart chart = RentChart.of(figure7());

    assertThat(chart.bars().getLast().title()).isEqualTo("Feb 26: Soll 4.160,00 €, Ist 3.535,00 €");
    assertThat(chart.description())
        .startsWith("Sep 25: Soll 4.160,00 €, Ist 4.160,00 €; Okt 25:")
        .endsWith("Summe: Soll 24.960,00 € · Ist 23.710,00 €.");
  }

  @Test
  @DisplayName("F-62: no rent due and nothing paid gives the empty state")
  void emptyState() {
    List<CashflowMonth> months = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      months.add(month(i, "0", "0"));
    }

    Chart chart = RentChart.of(months);

    assertThat(chart.empty()).isTrue();
    assertThat(chart.bars()).isEmpty();
  }

  @Test
  @DisplayName("F-62: a net credit month is drawn at 0, overpaid months get no difference label")
  void negativeAndOverpaid() {
    Chart chart = RentChart.of(List.of(month(0, "-100", "0"), month(1, "100", "150")));

    assertThat(chart.bars().getFirst().height()).isEqualTo("0.0");
    assertThat(chart.bars().getFirst().difference()).isNull();
    assertThat(chart.bars().get(1).difference()).isNull();
  }

  @Test
  @DisplayName("F-62: axis steps are 1, 2, 2.5 or 5 times a power of ten")
  void niceSteps() {
    assertThat(RentChart.niceStep(new BigDecimal("4160"))).isEqualByComparingTo("1000");
    assertThat(RentChart.niceStep(new BigDecimal("5000"))).isEqualByComparingTo("1000");
    assertThat(RentChart.niceStep(new BigDecimal("5001"))).isEqualByComparingTo("2000");
    assertThat(RentChart.niceStep(new BigDecimal("12000"))).isEqualByComparingTo("2500");
    assertThat(RentChart.niceStep(new BigDecimal("24960"))).isEqualByComparingTo("5000");
    assertThat(RentChart.niceStep(new BigDecimal("0.40"))).isEqualByComparingTo("0.1");
  }

  /** Figure 7: 4,160 € due every month, Jan and Feb 2026 each 625 € short. */
  private static List<CashflowMonth> figure7() {
    List<CashflowMonth> months = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      months.add(month(i, "4160", i >= 4 ? "3535" : "4160"));
    }
    return months;
  }

  private static CashflowMonth month(int offset, String due, String paid) {
    return new CashflowMonth(
        SEPTEMBER_2025.plusMonths(offset),
        Money.of(paid),
        Money.ZERO,
        Money.of(due),
        Money.of(paid),
        Money.ZERO);
  }
}
