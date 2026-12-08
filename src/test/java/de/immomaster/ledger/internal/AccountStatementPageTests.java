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
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-23: account statement page of a lease (figure 8) on {@code ledger/account-statement.sql}: the
 * T-20 scenario (October due 650 = base rent 500 + prepayment 150, payment 600 without designation)
 * plus the November charges. Rolled back.
 */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + AccountStatementPageTests.KEY)
@AutoConfigureMockMvc
@RecordApplicationEvents
@Transactional
@Sql("/ledger/account-statement.sql")
@Import({TestcontainersConfiguration.class, AccountStatementPageTests.FixedClock.class})
@WithMockUser(roles = "CLERK") // for the setup; requests set their own user
class AccountStatementPageTests {

  /** Test-only key (Base64 of 32 bytes), as in the other IBAN tests. */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final long LEASE = 8521;
  private static final String URL = "/ledger/leases/" + LEASE;
  private static final String IBAN = "DE89370400440532013000";

  /** "Today" is 20.11.2025 in Berlin: October and November are due. */
  @TestConfiguration(proxyBeanMethods = false)
  static class FixedClock {
    @Bean
    Clock clock() {
      return Clock.fixed(Instant.parse("2025-11-20T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    }
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;
  @MockitoSpyBean ExportAudit exportAudit;
  @Autowired MonthlyChargeService monthlyCharges;
  @Autowired PaymentService paymentService;
  @Autowired ApplicationEvents events;

  @BeforeEach
  void t20() {
    monthlyCharges.generateFor(LEASE, YearMonth.of(2025, 11));
    paymentService.record(
        new PaymentInput(
            LocalDate.of(2025, 10, 5), new BigDecimal("600"), IBAN, "Miete Oktober", LEASE));
  }

  @Test
  @DisplayName("F-23/T-20: October due 650, paid 600: running balance -50 and arrears 50")
  void t20Statement() throws Exception {
    String html = page(URL + "?referenceDate=2025-10-31&from=2025-10-01&to=2025-10-31", "CLERK");

    assertThat(html)
        .contains("Mietkonto Kim Kontomieter, Alex Mitmieter", "V-KA-01")
        .contains("Sollstellung 10/2025", "Kaltmiete 500,00 € · VZ Betriebskosten 150,00 €")
        .contains("Zahlung „Miete Oktober“", ">zugeordnet<")
        .contains("650,00 €", "600,00 €", "−650,00 €", "−50,00 €")
        .contains("2 Buchungen")
        .contains("Saldo zum <span>31.10.2025</span>", "Rückstand 50,00 €")
        .doesNotContain("Sollstellung 11/2025");
  }

  @Test
  @DisplayName("F-23/F-14: header names unit and area, contract card the deposit (figure 8)")
  @Sql("/ledger/account-statement.sql")
  @Sql(
      statements =
          "INSERT INTO deposit (lease_id, deposit_type, amount) VALUES (8521, 'CASH', 1500)")
  void unitAndDeposit() throws Exception {
    assertThat(page(URL, "MANAGEMENT"))
        .contains("Einheit KA1 (60 m²) · Vertrag V-KA-01")
        .contains(">Kim Kontomieter, Alex Mitmieter (KA1)<")
        .contains("<dd>1.500,00 €</dd>");
  }

  @Test
  @DisplayName("F-23: several units are listed, one without living area by code; no deposit: dash")
  void severalUnitsNoDeposit() throws Exception {
    jdbc.update(
        "INSERT INTO rental_unit (id, property_id, code, unit_type) OVERRIDING SYSTEM VALUE"
            + " VALUES (8512, 8501, 'Garage 1', 'GARAGE')");
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)"
            + " VALUES (8521, 8512, 1, '2025-10-01')");

    // The setup already loaded the lease; read it again with the second unit.
    entityManager.flush();
    entityManager.clear();

    assertThat(page(URL, "CLERK"))
        .contains("Einheiten KA1 (60 m²), Garage 1 · Vertrag V-KA-01")
        .contains("<dt>Kaution</dt><dd>–</dd>");
  }

  @Test
  @DisplayName("F-23/R-14: per month and component; charges not yet due don't count as arrears")
  void linesAtReferenceDate() throws Exception {
    // November's charges are booked on 01.11. but due only on the 3rd working day.
    String early = page(URL + "?referenceDate=2025-11-02&tab=sollstellungen", "CLERK");
    assertThat(early)
        .contains("Kaltmiete", "Vorauszahlung Betriebskosten")
        .contains("Rückstand 50,00 €")
        .doesNotContain(">11/2025<");

    String later = page(URL + "?referenceDate=2025-11-20&tab=sollstellungen", "CLERK");
    assertThat(later)
        .contains(">11/2025<", "Rückstand 700,00 €")
        .as("sum of the lines: due 1,300, paid 600, open 700")
        .contains("1.300,00 €", "700,00 €");
  }

  @Test
  @DisplayName("F-22/3.3.1: payments tab shows the allocation per E-03 and the IBAN masked")
  void paymentsTab() throws Exception {
    String html = page(URL + "?tab=zahlungen", "MANAGEMENT");

    assertThat(html)
        .contains("verrechnet: VZ Betriebskosten 10/2025 150,00 € → Kaltmiete 10/2025 450,00 €")
        .contains("DE** … 3000")
        .doesNotContain(IBAN, "DE89 3704");
  }

  @Test
  @DisplayName("F-23/3.3.1: an IBAN typed into the remittance info is never shown or exported")
  void ibanInRemittanceInfo() throws Exception {
    paymentService.record(
        new PaymentInput(
            LocalDate.of(2025, 11, 5),
            new BigDecimal("10"),
            IBAN,
            "Rest von DE89 3704 0044 0532 0130 00 Mai",
            LEASE));

    for (String tab : new String[] {"kontoauszug", "zahlungen"}) {
      assertThat(page(URL + "?tab=" + tab, "MANAGEMENT"))
          .contains("Rest von [IBAN] Mai")
          .doesNotContain("3704 0044");
    }
    String csv =
        mvc.perform(get(URL + "/export").with(user("m").roles("MANAGEMENT")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat(csv).contains("Rest von [IBAN] Mai").doesNotContain("3704 0044");
  }

  @Test
  @DisplayName("F-23: side and text filters, opening balance before the period")
  void filtersAndOpeningBalance() throws Exception {
    assertThat(page(URL + "?side=haben", "CLERK"))
        .contains("1 Buchungen", "Zahlung „Miete Oktober“")
        .doesNotContain("Sollstellung 10/2025");
    assertThat(page(URL + "?q=11/2025", "CLERK")).contains("1 Buchungen", "Sollstellung 11/2025");
    assertThat(page(URL + "?from=2025-11-01&to=2025-11-30", "CLERK"))
        .contains("Saldovortrag", "−50,00 €", "−700,00 €")
        .doesNotContain("Sollstellung 10/2025");
    assertThat(page(URL + "?from=2025-12-01&to=2025-11-01", "CLERK"))
        .contains("Der Zeitraum ist ungültig");
  }

  @Test
  @DisplayName("F-23/F-81: CSV export of the statement, UTF-8 with BOM, logged as export")
  void csvExport() throws Exception {
    MvcResult result =
        mvc.perform(
                get(URL + "/export?from=2025-10-01&to=2025-10-31").with(user("c").roles("CLERK")))
            .andExpect(status().isOk())
            .andReturn();
    byte[] bytes = result.getResponse().getContentAsByteArray();
    assertThat(bytes).startsWith((byte) 0xEF, (byte) 0xBB, (byte) 0xBF);
    String csv = new String(bytes, StandardCharsets.UTF_8);
    assertThat(csv)
        .contains("Datum;Buchung;Details;Art;Soll;Haben;Saldo")
        .contains("\"Sollstellung 10/2025\"", "650,00", "-50,00");
    assertThat(result.getResponse().getHeader("Content-Disposition"))
        .contains("kontoauszug-V-KA-01.csv");
    assertThat(events.stream(AuditEvent.class)).anyMatch(e -> e.action().equals("EXPORT_CREATED"));
    // Through ExportAudit, so it is published in a transaction and reaches the audit log (#215).
    verify(exportAudit)
        .record(
            argThat(e ->
                e.action().equals("EXPORT_CREATED") && e.objectType().equals("AccountStatement")));
  }

  @Test
  @DisplayName("F-23/3.3.1: all three roles may read; anonymous users go to the login")
  void permissions() throws Exception {
    for (String role : new String[] {"ADMIN", "CLERK", "MANAGEMENT"}) {
      mvc.perform(get(URL).with(user("u").roles(role))).andExpect(status().isOk());
    }
    mvc.perform(get(URL).with(anonymous()))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login"));
  }

  @Test
  @DisplayName("F-23: unknown and draft leases are not found")
  void notFound() throws Exception {
    mvc.perform(get("/ledger/leases/424242").with(user("u").roles("CLERK")))
        .andExpect(status().isNotFound());
    mvc.perform(get("/ledger/leases/8522").with(user("u").roles("CLERK")))
        .andExpect(status().isNotFound());
  }

  private String page(String url, String role) throws Exception {
    return mvc.perform(get(url).with(user("u").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }
}
