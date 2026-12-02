package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Month;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** F-62: the card "Warmmiete je Monat – Soll und Ist" on the dashboard (figure 7). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DashboardRentChartPageTests {

  private static final Address ADDRESS =
      new Address("Fachinformatikerstraße", "31", "42651", "Solingen");
  private static final PropertySummary REFERENCE =
      new PropertySummary(9001L, "Fachinformatikerstraße 31", ADDRESS, true);
  private static final String URL = "/dashboard?propertyId=9001&referenceDate=2026-02-28";

  @Autowired MockMvc mvc;
  @MockitoBean CashflowService cashflow;
  @MockitoBean DashboardService dashboard;
  @MockitoBean AlertService alerts;
  @MockitoBean PropertyService properties;

  @BeforeEach
  void setUp() {
    when(properties.findActive()).thenReturn(List.of(REFERENCE));
    when(properties.findById(9001L)).thenReturn(Optional.of(REFERENCE));
    when(dashboard.keyFigures(any(), any())).thenReturn(emptyFigures());
    when(alerts.openAlerts(any(), any())).thenReturn(List.of());
    // Figure 7: 4,160 € due every month; January and February 2026 each 625 € short.
    when(cashflow.report(eq(9001L), any()))
        .thenAnswer(i -> report(i.getArgument(1), Month.JANUARY, Month.FEBRUARY));
  }

  @Test
  @DisplayName("F-62: figure 7: 6 bars Sep 25 to Feb 26 from the reports of 2025 and 2026")
  void rendersSixMonthsAcrossYears() throws Exception {
    String html = page(URL);

    assertThat(count(html, "<rect class=\"paid\"")).isEqualTo(6);
    assertThat(count(html, "<line class=\"due\"")).isEqualTo(6);
    assertThat(html)
        .contains("Sep 25", "Okt 25", "Nov 25", "Dez 25", "Jan 26", "Feb 26")
        .doesNotContain("Aug 25", "Mär 26")
        .contains("height=\"121.5\"", "height=\"103.2\"")
        .contains("Summe: Soll 24.960,00 € · Ist 23.710,00 €")
        .contains("Ist (Zahlungseingang)", "Soll (Sollstellung)");
    assertThat(count(html, "−625,00 €")).isEqualTo(2);
    verify(cashflow).report(9001L, Year.of(2025));
    verify(cashflow).report(9001L, Year.of(2026));
  }

  @Test
  @DisplayName("F-62/3.5: the chart has a title and a description with all values (WCAG 2.1 AA)")
  void accessible() throws Exception {
    String html = page(URL);

    assertThat(html)
        .contains(
            "role=\"img\"",
            "aria-labelledby=\"rent-chart-title\"",
            "aria-describedby=\"rent-chart-desc\"")
        .contains("<title id=\"rent-chart-title\">Warmmiete je Monat – Soll und Ist</title>")
        .contains("<title>Feb 26: Soll 4.160,00 €, Ist 3.535,00 €</title>");
  }

  @Test
  @DisplayName("F-62: figure 7: the card links to the cashflow report of the year and property")
  void linksToCashflowReport() throws Exception {
    assertThat(page(URL))
        .contains("href=\"/reporting/cashflow?propertyId=9001&amp;year=2026\"")
        .contains("Cashflow-Bericht ›");
  }

  @Test
  @DisplayName("F-62: within one year only that year's report is used")
  void sixMonthsInOneYear() throws Exception {
    String html = page("/dashboard?propertyId=9001&referenceDate=2026-07-15");

    assertThat(html).contains("Feb 26", "Jul 26").doesNotContain("Jan 26", "Aug 26");
    verify(cashflow).report(9001L, Year.of(2026));
    verify(cashflow, never()).report(9001L, Year.of(2025));
  }

  @Test
  @DisplayName("F-62: empty state: no rent due and no payments in the 6 months")
  void emptyState() throws Exception {
    when(cashflow.report(eq(9001L), any())).thenAnswer(i -> zeros(i.getArgument(1)));

    String html = page(URL);

    assertThat(html)
        .contains("<span>6</span> Monaten gibt es keine Sollstellungen und keine Zahlungen.")
        .doesNotContain("<svg");
  }

  @Test
  @DisplayName("F-62/3.5: while the ledger is not ready the card says so and the page still loads")
  void ledgerNotReady() throws Exception {
    doThrow(new UnsupportedOperationException("stub")).when(cashflow).report(any(), any());

    String html = page(URL);

    assertThat(html)
        .contains("Die Zahlen aus den Mietkonten sind noch nicht verfügbar.")
        .contains("Kaltmiete")
        .doesNotContain("<svg");
  }

  private String page(String url) throws Exception {
    return mvc.perform(get(url).with(user("u").roles("CLERK")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  private static int count(String html, String text) {
    return (int) Pattern.compile(Pattern.quote(text)).matcher(html).results().count();
  }

  /** 4,160 € due every month, paid in full except 625 € short in the given months. */
  private static CashflowReport report(Year year, Month... shortMonths) {
    List<Month> shortOnes = List.of(shortMonths);
    List<CashflowMonth> months = new ArrayList<>();
    for (Month m : Month.values()) {
      Money due = Money.of("4160");
      Money paid = shortOnes.contains(m) && year.getValue() == 2026 ? Money.of("3535") : due;
      months.add(
          new CashflowMonth(
              YearMonth.of(year.getValue(), m), paid, Money.ZERO, due, paid, Money.ZERO));
    }
    return new CashflowReport(9001L, year, months);
  }

  private static CashflowReport zeros(Year year) {
    List<CashflowMonth> months = new ArrayList<>();
    for (Month m : Month.values()) {
      months.add(
          new CashflowMonth(
              year.atMonth(m), Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO));
    }
    return new CashflowReport(9001L, year, months);
  }

  private static DashboardFigures emptyFigures() {
    return new DashboardFigures(
        9001L,
        LocalDate.of(2026, 2, 28),
        0,
        0,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        0,
        0,
        BigDecimal.ZERO,
        Map.of(),
        Money.ZERO,
        Money.ZERO,
        Money.ZERO,
        Money.ZERO,
        null,
        Money.ZERO,
        Money.ZERO);
  }
}
