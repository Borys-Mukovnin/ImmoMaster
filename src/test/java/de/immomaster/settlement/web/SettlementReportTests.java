package de.immomaster.settlement.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-44: the verification report (Prüfbericht) of a calculated period as PDF. Results and heating
 * split are mocked; names and units come from the lease in {@code settlement/wizard.sql}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/settlement/wizard.sql")
@WithMockUser(roles = "CLERK")
class SettlementReportTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long PROPERTY = 7801;
  private static final long LEASE = 7831;
  private static final int YEAR = 2025;

  @Autowired MockMvc mvc;
  @Autowired SettlementService settlements;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  @MockitoBean SettlementResultService results;
  @MockitoBean CostService costs;
  @MockitoBean SettlementDeadlineService deadlines;

  private long calculatedPeriod(List<String> problems, int sharesPassed) {
    return calculatedPeriod(problems, sharesPassed, Money.of("348.88"));
  }

  private long calculatedPeriod(List<String> problems, int sharesPassed, Money partyBalance) {
    long id = settlements.createPeriod(PROPERTY, YEAR);
    // realistic status for a period with results; the results themselves are mocked
    jdbc.update("UPDATE settlement_period SET status = 'CALCULATED' WHERE id = ?", id);
    entityManager.clear();
    when(results.overview(id))
        .thenReturn(
            Optional.of(
                new SettlementOverview(
                    id,
                    Money.of("11294.96"),
                    Money.of("14560.00"),
                    Money.of("3265.04"),
                    BigDecimal.ZERO,
                    // Σ rounded party shares − tenant cost share as stored by the engine (R-12)
                    partyBalance.equals(Money.of("3265.05"))
                        ? new BigDecimal("-0.01")
                        : BigDecimal.ZERO,
                    new BigDecimal("0.0004"),
                    7,
                    7,
                    sharesPassed,
                    19,
                    problems,
                    List.of(
                        new PartyResult(
                            LEASE,
                            DateRange.ofYear(YEAR),
                            365,
                            Money.of("2411.12"),
                            Money.of("2760.00"),
                            partyBalance)))));
    when(results.heatingCostSplit(id))
        .thenReturn(
            Optional.of(
                HeatingCostSplit.of(
                    PROPERTY,
                    YEAR,
                    Money.of("2000"),
                    Money.of("689.53"),
                    BigDecimal.valueOf(70),
                    AllocationMethod.NHN)));
    return id;
  }

  private String pdfText(long id, RequestPostProcessor role) throws Exception {
    byte[] pdf =
        mvc.perform(get("/settlements/{id}/report.pdf", id).with(role))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    try (var document = Loader.loadPDF(pdf)) {
      return new PDFTextStripper().getText(document);
    }
  }

  @Test
  @DisplayName("F-44: the verification report contains the result overview of figure 6")
  void reportAsFigureSix() throws Exception {
    long id = calculatedPeriod(List.of(), 19);

    assertThat(pdfText(id, CLERK))
        .contains(
            "Prüfbericht Betriebskostenabrechnung 2025",
            "Assistentenhaus",
            "01.01.2025 – 31.12.2025",
            "Status Berechnet",
            "Kontrollsummen",
            "Einheiten = Gesamteinheiten (7/7)",
            "Σ Anteile = Kosten (19/19)",
            "Rundungsdifferenz ≤ 0,001 €",
            "Belegung lückenlos",
            "WVZ-Werte vollständig",
            "erfüllt",
            "Übersicht Liegenschaft",
            "Umlagefähige Kosten",
            "11.294,96 €",
            "Vorauszahlungen (IST)",
            "14.560,00 €",
            "Saldo gesamt (Guthaben)",
            "3.265,04 €",
            "Leerstandsanteil (Vermieter)",
            "Heizkosten (Verbrauch 70 % / Grund 30 %)",
            "2.689,53 €",
            "Mietpartei",
            "Mia Mieter4",
            "EG_R",
            "365",
            "2.411,12 €",
            "2.760,00 €",
            "Guthaben 348,88 €")
        .doesNotContain("verletzt", "Freigabe ist gesperrt");
  }

  @Test
  @DisplayName("R-12, F-44: the report shows the rounding difference of the party results")
  void reportShowsRoundingDifference() throws Exception {
    // property balance 3,265.04 €, party results rounded per party sum to 3,265.05 € (T-10)
    long id = calculatedPeriod(List.of(), 19, Money.of("3265.05"));

    assertThat(pdfText(id, CLERK))
        .contains(
            "Rundungsdifferenz Mietparteien (Ergebnisse je Mietpartei auf Cent gerundet)",
            "0,01 €");
  }

  @Test
  @DisplayName("R-12, F-44: without a rounding difference the report shows no such line")
  void reportWithoutRoundingDifference() throws Exception {
    long id = calculatedPeriod(List.of(), 19, Money.of("3265.04"));

    assertThat(pdfText(id, CLERK)).doesNotContain("auf Cent gerundet");
  }

  @Test
  @DisplayName("F-44, UC-10 4b: a violated control total and its problem are printed")
  void violatedControlTotal() throws Exception {
    long id = calculatedPeriod(List.of("„Hauswart“: Die Kontrollsumme ist nicht erfüllt."), 18);

    assertThat(pdfText(id, CLERK))
        .contains(
            "Σ Anteile = Kosten (18/19)",
            "verletzt",
            "Die Freigabe ist gesperrt:",
            "„Hauswart“: Die Kontrollsumme ist nicht erfüllt.");
  }

  @Test
  @DisplayName("F-44, R-11: an additional payment is printed as Nachzahlung")
  void additionalPayment() throws Exception {
    long id = calculatedPeriod(List.of(), 19, Money.of("-100.00"));

    assertThat(pdfText(id, CLERK)).contains("Nachzahlung 100,00 €").doesNotContain("-100,00");
  }

  @Test
  @DisplayName("F-44, R-11: a balance of zero is printed as ausgeglichen without an amount")
  void settledBalance() throws Exception {
    long id = calculatedPeriod(List.of(), 19, Money.of("0.00"));

    assertThat(pdfText(id, CLERK))
        .contains("ausgeglichen")
        .doesNotContain("Guthaben 0,00", "Nachzahlung 0,00");
  }

  @Test
  @DisplayName("F-44: management may download the report (read-only), as an attachment")
  void managementDownloads() throws Exception {
    long id = calculatedPeriod(List.of(), 19);

    mvc.perform(get("/settlements/{id}/report.pdf", id).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            header()
                .string(
                    "Content-Disposition",
                    org.hamcrest.Matchers.containsString(
                        "filename*=UTF-8''Pr%C3%BCfbericht%202025%20Assistentenhaus.pdf")));
  }

  @Test
  @DisplayName("F-81: downloading the report is logged as an export with user and period")
  void exportIsAudited() throws Exception {
    long id = calculatedPeriod(List.of(), 19);

    pdfText(id, CLERK);

    // the audit entry itself: SettlementReportExportAuditTests
    verify(results).recordReportExport(id, "c");
  }

  @Test
  @DisplayName("F-44: no report for a period that is not calculated or does not exist")
  void notCalculated() throws Exception {
    long id = settlements.createPeriod(PROPERTY, YEAR);
    when(results.overview(id)).thenReturn(Optional.empty());

    mvc.perform(get("/settlements/{id}/report.pdf", id).with(CLERK))
        .andExpect(status().isNotFound());
    mvc.perform(get("/settlements/{id}/report.pdf", 999_999).with(CLERK))
        .andExpect(status().isNotFound());
    verify(results, never()).recordReportExport(anyLong(), anyString());
  }

  @Test
  @DisplayName("F-44: anonymous users cannot download the report")
  void anonymousUser() throws Exception {
    long id = calculatedPeriod(List.of(), 19);

    mvc.perform(get("/settlements/{id}/report.pdf", id).with(anonymous()))
        .andExpect(status().is3xxRedirection());
  }

  @Test
  @DisplayName("F-44: the file name drops characters that Windows forbids")
  void fileName() {
    assertThat(SettlementReportController.fileName(2025, "Haus A/B: \"Nord\""))
        .isEqualTo("Prüfbericht 2025 Haus A_B_ _Nord_.pdf");
    assertThat(SettlementReportController.fileName(2028, "  ")).isEqualTo("Prüfbericht 2028.pdf");
  }
}
