package de.immomaster.settlement.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.PrecheckCheck;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementRunResult;
import de.immomaster.settlement.SettlementService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC-10 step 4 (figure 6): pre-check, calculation and result overview. Pre-check, calculation and
 * results are mocked; names and units come from the lease in {@code settlement/wizard.sql}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/settlement/wizard.sql")
@WithMockUser(roles = "CLERK")
class SettlementCalculationPagesTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long PROPERTY = 7801;
  private static final long LEASE = 7831;
  private static final int YEAR = 2025;

  @Autowired MockMvc mvc;
  @Autowired SettlementService settlements;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  @MockitoBean PrecheckService precheck;
  @MockitoBean SettlementCalculationService calculation;
  @MockitoBean SettlementResultService results;
  @MockitoBean CostService costs;
  @MockitoBean SettlementDeadlineService deadlines;

  private long period(PrecheckItem... items) {
    long id = settlements.createPeriod(PROPERTY, YEAR);
    when(precheck.precheck(id))
        .thenReturn(
            new PrecheckResult(PROPERTY, YEAR, DateRange.ofYear(YEAR), List.of(items), Set.of()));
    return id;
  }

  private static PrecheckItem ok(PrecheckCheck check) {
    return new PrecheckItem(check, PrecheckStatus.OK, "In Ordnung.", null, check.name());
  }

  private static SettlementOverview overview(long id, List<String> problems, int sharesPassed) {
    return overview(id, problems, sharesPassed, "348.88");
  }

  private static SettlementOverview overview(
      long id, List<String> problems, int sharesPassed, String partyBalance) {
    return new SettlementOverview(
        id,
        Money.of("11294.96"),
        Money.of("14560.00"),
        Money.of(partyBalance).isNegative() ? Money.of("-120.00") : Money.of("3265.04"),
        BigDecimal.ZERO,
        // Σ rounded party shares − tenant cost share as stored by the engine (R-12, T-10)
        "3265.05".equals(partyBalance) ? new BigDecimal("-0.01") : BigDecimal.ZERO,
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
                Money.of(partyBalance))));
  }

  @Test
  @DisplayName(
      "F-41, UC-10 4a: pre-check with errors lists direct links and blocks the calculation")
  void precheckErrors() throws Exception {
    long id =
        period(
            new PrecheckItem(
                PrecheckCheck.INVOICES,
                PrecheckStatus.ERROR,
                "„Grundsteuer“ hat keine Belege.",
                "/costs/items/5",
                "INVOICES:5"),
            new PrecheckItem(
                PrecheckCheck.INVOICES,
                PrecheckStatus.WARNING,
                "„Winterdienst“ ist 0,00 €.",
                null,
                "INVOICES:6"));

    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Betriebskostenabrechnung 2025 – Berechnung prüfen"),
                        containsString("Fehler"),
                        containsString("„Grundsteuer“ hat keine Belege."),
                        containsString("href=\"/costs/items/5\""),
                        containsString("value=\"INVOICES:6\""),
                        containsString("Bestätigung speichern"),
                        containsString("noch keine Berechnung"),
                        containsString("disabled=\"disabled\">Berechnen"))));
  }

  @Test
  @DisplayName("F-44, R-13: result overview with control totals and parties exactly as in figure 6")
  void overviewAsFigureSix() throws Exception {
    long id = period(ok(PrecheckCheck.USAGE_DATA), ok(PrecheckCheck.CONSUMPTION_READINGS));
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19)));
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

    mvc.perform(get("/settlements/{id}/calculation", id).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Kontrollsummen"),
                        containsString("Einheiten = Gesamteinheiten (7/7)"),
                        containsString("Σ Anteile = Kosten (19/19)"),
                        containsString("Rundungsdifferenz ≤ 0,001 €"),
                        containsString("Belegung lückenlos"),
                        containsString("WVZ-Werte vollständig"),
                        containsString("Übersicht Liegenschaft"),
                        containsString("11.294,96 €"),
                        containsString("14.560,00 €"),
                        containsString("Saldo gesamt (Guthaben)"),
                        containsString("3.265,04 €"),
                        containsString("Leerstandsanteil (Vermieter)"),
                        containsString("Heizkosten (Verbrauch 70 % / Grund 30 %)"),
                        containsString("2.689,53 €"))))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Mia Mieter4"),
                        containsString("EG_R"),
                        containsString(">365</td>"),
                        containsString(">Mietpartei</th>"),
                        containsString(">Einheit</th>"),
                        containsString(">Tage</th>"),
                        containsString(">Kostenanteil</th>"),
                        containsString(">Vorauszahlung</th>"),
                        containsString(">Ergebnis</th>"),
                        containsString("Zurück"),
                        containsString(
                            "href=\"/settlements/" + id + "/report.pdf\">Prüfbericht (PDF)"),
                        containsString("2.411,12 €"),
                        containsString("2.760,00 €"),
                        containsString("Guthaben 348,88 €"),
                        not(containsString("Neu berechnen")),
                        not(containsString("Bestätigung speichern")))));
  }

  @Test
  @DisplayName(
      "R-12, F-44: step 4 shows the rounding difference between property and party results")
  void overviewShowsRoundingDifference() throws Exception {
    long id = period(ok(PrecheckCheck.USAGE_DATA), ok(PrecheckCheck.CONSUMPTION_READINGS));
    // property balance 3,265.04 €, the party results rounded per party sum to 3,265.05 € (T-10)
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19, "3265.05")));

    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString(">Rundungsdifferenz Mietparteien</dt>"),
                        containsString(">0,01 €</dd>"),
                        containsString("einzeln auf Cent gerundet"))));
  }

  @Test
  @DisplayName("R-12, F-44: step 4 shows no rounding difference line when there is none")
  void overviewWithoutRoundingDifference() throws Exception {
    long id = period(ok(PrecheckCheck.USAGE_DATA), ok(PrecheckCheck.CONSUMPTION_READINGS));
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19, "3265.04")));

    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString(">Rundungsdifferenz Mietparteien</dt>"))));
  }

  @Test
  @DisplayName("F-44, F-12: without a main tenant the overview names the co-tenant")
  void coTenantWithoutMainTenant() throws Exception {
    jdbc.update("UPDATE lease_party SET party_role = 'CO_TENANT' WHERE lease_id = ?", LEASE);
    long id = period(ok(PrecheckCheck.USAGE_DATA));
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19)));

    mvc.perform(get("/settlements/{id}/calculation", id).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Mia Mieter4")));
  }

  @Test
  @DisplayName("UC-10 4b: a violated control total is shown and blocks the release")
  void violatedControlTotal() throws Exception {
    long id = period();
    when(results.overview(id))
        .thenReturn(
            Optional.of(
                overview(id, List.of("„Hauswart“: Die Kontrollsumme ist nicht erfüllt."), 18)));

    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Freigabe gesperrt"),
                        containsString("„Hauswart“: Die Kontrollsumme ist nicht erfüllt."),
                        containsString("Σ Anteile = Kosten (18/19)"),
                        containsString("verletzt:"),
                        containsString("Neu berechnen"),
                        containsString("Prüfbericht (PDF)"),
                        containsString("Weiter zur Freigabe"))));
  }

  @Test
  @DisplayName("R-11, F-44: an additional payment and a settled balance are labelled as such")
  void resultLabels() throws Exception {
    long id = period();
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19, "-120.00")));
    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Nachzahlung 120,00 €"),
                        containsString("Saldo gesamt (Nachzahlung)"),
                        containsString("text-danger"))));

    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19, "0.00")));
    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(content().string(containsString(">ausgeglichen</td>")));
  }

  @Test
  @DisplayName("F-46: a released period shows its results without pre-check and recalculation")
  void lockedPeriod() throws Exception {
    long id = period();
    jdbc.update(
        "UPDATE settlement_period SET status = 'RELEASED', release_number = 1, released_at = now() WHERE id = ?",
        id);
    entityManager.clear();
    when(results.overview(id)).thenReturn(Optional.of(overview(id, List.of(), 19)));
    mvc.perform(get("/settlements/{id}/calculation", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Status: Freigegeben"),
                        containsString("Guthaben 348,88 €"),
                        not(containsString("Vorprüfung")),
                        not(containsString("Neu berechnen")))));
  }

  @Test
  @DisplayName("F-42: clerks start the calculation with the loaded version; errors become messages")
  void calculate() throws Exception {
    long id = period();
    when(calculation.calculate(id, 0))
        .thenReturn(
            new SettlementRunResult(settlements.findPeriod(id).orElseThrow(), 5, List.of()));
    mvc.perform(
            post("/settlements/{id}/calculation", id)
                .with(CLERK)
                .with(csrf())
                .param("version", "0"))
        .andExpect(redirectedUrl("/settlements/" + id + "/calculation"))
        .andExpect(
            flash().attribute("success", "Berechnung abgeschlossen: 5 Mietparteien abgerechnet."));
    verify(calculation).calculate(id, 0);

    when(calculation.calculate(eq(id), anyLong()))
        .thenThrow(new BusinessException("Die Vorprüfung hat Fehler."));
    mvc.perform(
            post("/settlements/{id}/calculation", id)
                .with(CLERK)
                .with(csrf())
                .param("version", "0"))
        .andExpect(flash().attribute("error", "Die Vorprüfung hat Fehler."));
  }

  @Test
  @DisplayName("F-41: confirming warnings stores exactly the ticked keys")
  void confirmWarnings() throws Exception {
    long id = period();
    mvc.perform(
            post("/settlements/{id}/precheck", id)
                .with(CLERK)
                .with(csrf())
                .param("warning", "INVOICES:6"))
        .andExpect(flash().attribute("success", "Bestätigung der Hinweise gespeichert."));
    verify(precheck).confirmWarnings(id, List.of("INVOICES:6"));
  }

  @Test
  @DisplayName("UC-10: management may not calculate or confirm warnings (403)")
  void managementForbidden() throws Exception {
    long id = period();
    mvc.perform(
            post("/settlements/{id}/calculation", id)
                .with(MANAGEMENT)
                .with(csrf())
                .param("version", "0"))
        .andExpect(status().isForbidden());
    mvc.perform(post("/settlements/{id}/precheck", id).with(MANAGEMENT).with(csrf()))
        .andExpect(status().isForbidden());
    verify(calculation, never()).calculate(anyLong(), anyLong());
  }
}
