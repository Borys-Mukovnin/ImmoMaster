package de.immomaster.ledger.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.ledger.web.ExportAudit;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Arrays;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-23: property list and balances per property. Accounts on 31.10.2025: KA1 is T-20 (due 650, paid
 * 600), KA2 paid 700 for 300, KA3 is settled and ended that day. Rolled back.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Transactional
@Sql({"/ledger/account-statement.sql", "/ledger/property-balances.sql"})
@Import({TestcontainersConfiguration.class, PropertyBalancesPageTests.FixedClock.class})
@WithMockUser(roles = "CLERK") // for the setup; requests set their own user
class PropertyBalancesPageTests {

  private static final String URL = "/ledger/properties/8501";
  private static final String OCTOBER = URL + "?referenceDate=2025-10-31";

  /** "Today" is 20.11.2025 in Berlin: October and November are due. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2025-11-20T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired MockMvc mvc;
  @MockitoSpyBean ExportAudit exportAudit;
  @Autowired MonthlyChargeService monthlyCharges;
  @Autowired PaymentService paymentService;
  @Autowired ApplicationEvents events;

  @BeforeEach
  void accounts() {
    for (long lease : new long[] {8521, 8523, 8524, 8525}) {
      monthlyCharges.generateFor(lease, YearMonth.of(2025, 11));
    }
    pay(8521, "600");
    pay(8523, "700");
    pay(8524, "200");
  }

  private void pay(long lease, String amount) {
    paymentService.record(
        new PaymentInput(
            LocalDate.of(2025, 10, 5), new BigDecimal(amount), null, "Miete Oktober", lease));
  }

  @Test
  @DisplayName("F-23/T-20: due, paid, balance and arrears per lease of the property, and the sums")
  void balancesAndTotals() throws Exception {
    String html = page(OCTOBER, "CLERK");

    assertThat(row(html, "V-KA-01"))
        .contains("Kim Kontomieter, Alex Mitmieter", "KA1")
        .contains("href=\"/ledger/leases/8521?referenceDate=2025-10-31\"")
        .containsSubsequence("650,00 €", "600,00 €", "−50,00 €", "50,00 €", "Rückstand");
    assertThat(row(html, "V-KA-02"))
        .containsSubsequence("300,00 €", "700,00 €", "400,00 €", "0,00 €", "Guthaben");
    assertThat(row(html, "V-KA-03"))
        .containsSubsequence("200,00 €", "200,00 €", "0,00 €", "0,00 €", "ausgeglichen");
    // Credit of one lease never hides the arrears of another: balance +350, arrears 50.
    assertThat(row(html, "Summe (3 Verträge)"))
        .containsSubsequence("1.150,00 €", "1.500,00 €", "350,00 €", "50,00 €");
    assertThat(html).doesNotContain("V-KA-DRAFT", "V-NB-01");
  }

  @Test
  @DisplayName("F-23/R-14: charges count from their due date; the reference date defaults to today")
  void referenceDate() throws Exception {
    // November's charges are booked on 01.11. but due only on the 3rd working day (05.11.).
    assertThat(row(page(URL + "?referenceDate=2025-11-04", "CLERK"), "V-KA-01"))
        .containsSubsequence("650,00 €", "600,00 €", "−50,00 €", "50,00 €");
    assertThat(row(page(URL + "?referenceDate=2025-11-05", "CLERK"), "V-KA-01"))
        .containsSubsequence("1.300,00 €", "600,00 €", "−700,00 €", "700,00 €");

    String today = page(URL, "CLERK");
    assertThat(today).contains("Stichtag 20.11.2025");
    assertThat(row(today, "V-KA-01")).contains("−700,00 €");
    assertThat(row(today, "V-KA-03"))
        .as("a lease that ended before keeps its party and unit")
        .contains("Ömer Ausgezogen", "KA3");

    assertThat(page(URL + "?referenceDate=2025-09-30", "CLERK"))
        .contains("Keine Mietkonten mit Buchungen")
        .doesNotContain("V-KA-01");
  }

  @Test
  @DisplayName("F-23/3.5: filter by state and text; the sums follow the filter")
  void filters() throws Exception {
    String arrears = page(OCTOBER + "&state=rueckstand", "CLERK");
    assertThat(arrears).contains("V-KA-01").doesNotContain("V-KA-02", "V-KA-03");
    assertThat(row(arrears, "Summe (1 Vertrag)")).containsSubsequence("650,00 €", "600,00 €");
    assertThat(page(OCTOBER + "&state=guthaben", "CLERK"))
        .contains("V-KA-02")
        .doesNotContain("V-KA-01", "V-KA-03");
    assertThat(page(OCTOBER + "&state=ausgeglichen", "CLERK"))
        .contains("V-KA-03")
        .doesNotContain("V-KA-01", "V-KA-02");
    assertThat(page(OCTOBER + "&q=ka2", "CLERK")).contains("V-KA-02").doesNotContain("V-KA-01");
    assertThat(page(OCTOBER + "&q=V-KA-03", "CLERK"))
        .contains("Ömer Ausgezogen")
        .doesNotContain("Zora Vorauszahler");
    assertThat(page(OCTOBER + "&q=mitmieter", "CLERK"))
        .contains("V-KA-01")
        .doesNotContain("V-KA-02", "V-KA-03");
  }

  @Test
  @DisplayName("F-23/3.5: columns sort both ways")
  void sorting() throws Exception {
    assertThat(page(OCTOBER + "&sort=balance&dir=desc", "CLERK"))
        .containsSubsequence("aria-sort=\"descending\"", "V-KA-02", "V-KA-03", "V-KA-01");
    assertThat(page(OCTOBER + "&sort=balance&dir=asc", "CLERK"))
        .containsSubsequence("aria-sort=\"ascending\"", "V-KA-01", "V-KA-03", "V-KA-02");
  }

  @Test
  @DisplayName("F-23/3.5: odd page numbers don't fail; links keep date, filter, search and order")
  void pagesAndLinks() throws Exception {
    assertThat(page(OCTOBER + "&page=-1", "CLERK")).contains("V-KA-01", "Zeige 1–3 von 3");
    assertThat(page(OCTOBER + "&page=5", "CLERK"))
        .contains("Keine Einträge auf dieser Seite, 3 insgesamt")
        .doesNotContain("V-KA-01");

    String filter = "referenceDate=2025-10-31&amp;state=rueckstand&amp;q=50%20%25";
    assertThat(page(OCTOBER + "&state=rueckstand&q=50 %&sort=due&dir=asc", "CLERK"))
        .contains(URL + "?" + filter + "&amp;sort=due&amp;dir=desc\"")
        .contains(URL + "?" + filter + "&amp;sort=tenant&amp;dir=asc\"")
        .contains(URL + "/export?" + filter + "&amp;sort=due&amp;dir=asc\"");
  }

  @Test
  @DisplayName("F-23: a lease that starts later is listed once its first rent is paid")
  void paidBeforeStart() throws Exception {
    paymentService.record(
        new PaymentInput(
            LocalDate.of(2025, 11, 18), new BigDecimal("80"), null, "Erste Miete", 8526L));

    assertThat(page(URL + "?referenceDate=2025-11-17", "CLERK")).doesNotContain("V-KA-04");
    assertThat(row(page(URL, "CLERK"), "V-KA-04"))
        .contains("Nora Nachbar", "KA4")
        .containsSubsequence("0,00 €", "80,00 €", "80,00 €", "Guthaben");
  }

  @Test
  @DisplayName("F-23/F-81: CSV export of the filtered list with sums, logged as export")
  void csvExport() throws Exception {
    MvcResult result =
        mvc.perform(
                get(URL + "/export?referenceDate=2025-10-31&state=rueckstand")
                    .with(user("m").roles("MANAGEMENT")))
            .andExpect(status().isOk())
            .andReturn();

    byte[] bytes = result.getResponse().getContentAsByteArray();
    assertThat(bytes).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    assertThat(new String(bytes, StandardCharsets.UTF_8).lines())
        .containsExactly(
            "\uFEFFSalden;\"Kontohaus\"",
            "Stichtag;31.10.2025",
            "Mietpartei;Einheit;Vertrag;Soll;Bezahlt;Saldo;Rückstand",
            "\"Kim Kontomieter, Alex Mitmieter\";\"KA1\";\"V-KA-01\";650,00;600,00;-50,00;50,00",
            "Summe;;;650,00;600,00;-50,00;50,00");
    assertThat(result.getResponse().getHeader("Content-Disposition"))
        .contains("salden-8501-2025-10-31.csv");
    assertThat(events.stream(AuditEvent.class))
        .anyMatch(
            e -> e.action().equals("EXPORT_CREATED") && e.objectType().equals("PropertyBalances"));
    // Through ExportAudit, so it is published in a transaction and reaches the audit log (#215).
    verify(exportAudit)
        .record(
            argThat(e ->
                e.action().equals("EXPORT_CREATED") && e.objectType().equals("PropertyBalances")));
  }

  @Test
  @DisplayName("F-23: the entry page lists all properties, deactivated ones marked")
  void index() throws Exception {
    String html = page("/ledger", "MANAGEMENT");

    assertThat(row(html, "Kontohaus"))
        .contains("href=\"/ledger/properties/8501\"", "Teststraße 85, 42651 Solingen")
        .doesNotContain("deaktiviert");
    assertThat(row(html, "Nachbarhaus")).contains("(deaktiviert)");
  }

  @Test
  @DisplayName("F-23/3.3.1: all roles read; only ADMIN and CLERK get the link to record a payment")
  void permissions() throws Exception {
    for (String url : new String[] {"/ledger", URL, "/ledger/leases/8521"}) {
      assertThat(page(url, "ADMIN")).contains("href=\"/ledger/payments/new");
      assertThat(page(url, "CLERK")).contains("href=\"/ledger/payments/new");
      assertThat(page(url, "MANAGEMENT")).doesNotContain("/ledger/payments/new");
      mvc.perform(get(url).with(anonymous()))
          .andExpect(status().is3xxRedirection())
          .andExpect(redirectedUrl("/login"));
    }
    mvc.perform(get(URL + "/export").with(anonymous())).andExpect(redirectedUrl("/login"));
    assertThat(page("/ledger/leases/8521", "CLERK"))
        .contains("href=\"/ledger/payments/new?leaseId=8521\"")
        .contains("href=\"/ledger/properties/8501?referenceDate=2025-11-20\"");
  }

  @Test
  @DisplayName("F-23: an unknown property is not found")
  void notFound() throws Exception {
    for (String url :
        new String[] {"/ledger/properties/424242", "/ledger/properties/424242/export"}) {
      mvc.perform(get(url).with(user("u").roles("CLERK"))).andExpect(status().isNotFound());
    }
  }

  /** The table row that contains the text. */
  private static String row(String html, String text) {
    // Skip the part before the first row: the header's property selector names the properties too.
    return Arrays.stream(html.split("<tr"))
        .skip(1)
        .filter(r -> r.contains(text))
        .findFirst()
        .map(r -> r.substring(0, r.indexOf("</tr>")))
        .orElseThrow(() -> new AssertionError("no row with " + text));
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("u").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }
}
