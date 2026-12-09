package de.immomaster.settlement.web;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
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
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelService;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC-10 step 5 "Freigeben" (F-46, F-25) and the role checks of the whole wizard. Release, results
 * and pre-check are mocked; the period status is set in the database.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/settlement/wizard.sql")
@WithMockUser(roles = "CLERK")
class SettlementReleasePagesTests {

  private static final RequestPostProcessor ADMIN = user("a").roles("ADMIN");
  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long PROPERTY = 7801;
  private static final int YEAR = 2025;

  @Autowired MockMvc mvc;
  @Autowired SettlementService settlements;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  @MockitoBean SettlementReleaseService release;
  @MockitoBean SettlementResultService results;
  @MockitoBean SettlementCalculationService calculation;
  @MockitoBean PrecheckService precheck;
  @MockitoBean CostService costs;
  @MockitoBean FuelService fuel;
  @MockitoBean Co2CostService co2;
  @MockitoBean SettlementDeadlineService deadlines;

  /** A period in the given status; a released one was released by sb1 at 14:05 Berlin time. */
  private long period(String status, boolean controlTotalsPassed) {
    long id = settlements.createPeriod(PROPERTY, YEAR);
    jdbc.update(
        "UPDATE settlement_period SET status = ?, control_totals_passed = ?, release_number = ?,"
            + " released_at = ?::timestamptz, released_by = ? WHERE id = ?",
        status,
        controlTotalsPassed,
        status.equals("RELEASED") ? 1 : 0,
        status.equals("RELEASED") ? "2026-02-10T13:05:00Z" : null,
        status.equals("RELEASED") ? "sb1" : null,
        id);
    entityManager.clear();
    when(precheck.precheck(id))
        .thenReturn(
            new PrecheckResult(PROPERTY, YEAR, DateRange.ofYear(YEAR), List.of(), Set.of()));
    if (!status.equals("OPEN")) {
      when(results.overview(id))
          .thenReturn(Optional.of(overview(id, controlTotalsPassed ? List.of() : PROBLEMS)));
    }
    return id;
  }

  private static final List<String> PROBLEMS =
      List.of("Hausstrom: Σ Anteile 120,00 € ≠ Kosten 121,00 €.");

  private static SettlementOverview overview(long id, List<String> problems) {
    DateRange year = DateRange.ofYear(YEAR);
    return new SettlementOverview(
        id,
        Money.of("1100.00"),
        Money.of("1200.00"),
        Money.of("100.00"),
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        BigDecimal.ZERO,
        3,
        3,
        problems.isEmpty() ? 5 : 4,
        5,
        problems,
        List.of(
            new PartyResult(
                7831, year, 365, Money.of("500.00"), Money.of("650.00"), Money.of("150.00")),
            new PartyResult(
                7832, year, 365, Money.of("350.00"), Money.of("330.00"), Money.of("-20.00")),
            new PartyResult(
                7833,
                new DateRange(LocalDate.of(YEAR, 1, 1), LocalDate.of(YEAR, 6, 30)),
                181,
                Money.of("250.00"),
                Money.of("220.00"),
                Money.of("-30.00"))));
  }

  @Test
  @DisplayName("F-46, F-25: a calculated period shows what is booked and asks before the release")
  void releasable() throws Exception {
    long id = period("CALCULATED", true);
    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("aria-current=\"step\">5 Freigeben"),
                        containsString("Das wird gebucht"),
                        containsString("1.100,00 €"),
                        containsString("1.200,00 €"),
                        containsString(">Mietparteien mit Guthaben</dt>"),
                        containsString(">150,00 €</dd>"),
                        containsString(
                            "Mietparteien mit Nachzahlung</dt><dd class=\"col-4 text-end"
                                + " fw-semibold\">2</dd>"),
                        containsString("fällig <span>30</span> Tage"),
                        containsString(">50,00 €</dd>"),
                        containsString(
                            "data-confirm=\"Abrechnung 2025 wirklich freigeben? Die Periode wird"
                                + " gesperrt"),
                        containsString("name=\"version\""),
                        not(containsString("Freigabe gesperrt")),
                        not(containsString("disabled=\"disabled\">Freigeben")),
                        containsString(">Freigeben</button>"),
                        not(containsString(">Rundungsdifferenz Mietparteien</dt>")),
                        not(containsString("Wieder öffnen")))));
  }

  @Test
  @DisplayName(
      "R-12: release page shows the rounding difference between property balance and party"
          + " results")
  void releaseShowsRoundingDifference() throws Exception {
    long id = period("CALCULATED", true);
    DateRange year = DateRange.ofYear(YEAR);
    // as in the 2025 reference case: property balance 14,560.00 − 11,294.96 = 3,265.04 €, the
    // party results rounded per party sum to 3,265.05 € (T-10)
    when(results.overview(id))
        .thenReturn(
            Optional.of(
                new SettlementOverview(
                    id,
                    Money.of("11294.96"),
                    Money.of("14560.00"),
                    Money.of("3265.04"),
                    BigDecimal.ZERO,
                    new BigDecimal("-0.01"), // Σ rounded shares 11,294.95 − 11,294.96 (R-12)
                    BigDecimal.ZERO,
                    7,
                    7,
                    19,
                    19,
                    List.of(),
                    List.of(
                        new PartyResult(
                            7831,
                            year,
                            365,
                            Money.of("8000.00"),
                            Money.of("11512.41"),
                            Money.of("3512.41")),
                        new PartyResult(
                            7832,
                            year,
                            365,
                            Money.of("3294.95"),
                            Money.of("3047.59"),
                            Money.of("-247.36"))))));

    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString(">3.265,04 €</dd>"),
                        containsString(">3.512,41 €</dd>"),
                        containsString(">Rundungsdifferenz Mietparteien</dt>"),
                        containsString(">0,01 €</dd>"),
                        containsString("einzeln auf Cent gerundet"))));
  }

  @Test
  @DisplayName("UC-10 4b: violated control totals block the release and name the problem")
  void blockedByControlTotals() throws Exception {
    long id = period("CALCULATED", false);
    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Freigabe gesperrt:"),
                        containsString("Hausstrom: Σ Anteile 120,00 € ≠ Kosten 121,00 €."),
                        containsString("disabled=\"disabled\">Freigeben</button>"))));
  }

  @Test
  @DisplayName("UC-10: without a calculation step 5 points back to step 4 and offers no release")
  void notCalculated() throws Exception {
    long id = period("OPEN", false);
    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Für diese Periode liegt noch keine Berechnung vor."),
                        not(containsString(">Freigeben</button>")),
                        not(containsString("Freigabe gesperrt")))));
  }

  @Test
  @DisplayName(
      "F-46, F-25: the release is delegated with the version and reports the release number")
  void release() throws Exception {
    long id = period("CALCULATED", true);
    when(release.release(id, 3L)).thenReturn(1);
    mvc.perform(
            post("/settlements/{id}/release", id).param("version", "3").with(csrf()).with(CLERK))
        .andExpect(redirectedUrl("/settlements/" + id + "/release"))
        .andExpect(
            flash()
                .attribute(
                    "success",
                    "Abrechnung freigegeben (Freigabe Nr. 1). Die Ergebnisse sind ins Mietkonto"
                        + " gebucht."));
    verify(release).release(id, 3L);
  }

  @Test
  @DisplayName("UC-10 4b, F-85: a refused or concurrent release shows a German message")
  void releaseRefused() throws Exception {
    long id = period("CALCULATED", false);
    when(release.release(id, 3L))
        .thenThrow(new BusinessException("Die Kontrollsummen sind nicht erfüllt."));
    mvc.perform(
            post("/settlements/{id}/release", id).param("version", "3").with(csrf()).with(CLERK))
        .andExpect(flash().attribute("error", "Die Kontrollsummen sind nicht erfüllt."));

    when(release.release(id, 4L)).thenThrow(new OptimisticLockingFailureException("stale"));
    mvc.perform(
            post("/settlements/{id}/release", id).param("version", "4").with(csrf()).with(CLERK))
        .andExpect(
            flash()
                .attribute(
                    "error",
                    "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und"
                        + " erneut versuchen."));
  }

  @Test
  @DisplayName("F-46: a released period shows who released it; only an administrator can reopen")
  void released() throws Exception {
    long id = period("RELEASED", true);
    mvc.perform(get("/settlements/{id}/release", id).with(ADMIN))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Status: Freigegeben"),
                        containsString("Gebuchte Ergebnisse"),
                        containsString("Freigabe Nr. 1 am 10.02.2026 um 14:05 Uhr durch sb1."),
                        containsString("Wieder öffnen"),
                        containsString("name=\"reason\""),
                        containsString("data-confirm=\"Periode wirklich wieder öffnen?"),
                        not(containsString(">Freigeben</button>")))));
    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Freigabe Nr. 1 am 10.02.2026"),
                        not(containsString("Wieder öffnen")))));
  }

  @Test
  @DisplayName("UC-10 5a: an administrator reopens with a reason and continues at step 4")
  void reopen() throws Exception {
    long id = period("RELEASED", true);
    mvc.perform(
            post("/settlements/{id}/reopen", id)
                .param("reason", "  Beleg Hausstrom fehlte  ")
                .param("version", "5")
                .with(csrf())
                .with(ADMIN))
        .andExpect(redirectedUrl("/settlements/" + id + "/calculation"))
        .andExpect(
            flash()
                .attribute(
                    "success",
                    "Periode wieder geöffnet. Bitte neu berechnen und erneut freigeben."));
    verify(release).reopen(id, "Beleg Hausstrom fehlte", 5L);

    doThrow(new BusinessException("Bitte eine Begründung angeben."))
        .when(release)
        .reopen(id, "", 5L);
    mvc.perform(post("/settlements/{id}/reopen", id).param("version", "5").with(csrf()).with(ADMIN))
        .andExpect(redirectedUrl("/settlements/" + id + "/release"))
        .andExpect(flash().attribute("error", "Bitte eine Begründung angeben."));

    doThrow(new OptimisticLockingFailureException("stale"))
        .when(release)
        .reopen(id, "Beleg fehlte", 4L);
    mvc.perform(
            post("/settlements/{id}/reopen", id)
                .param("reason", "Beleg fehlte")
                .param("version", "4")
                .with(csrf())
                .with(ADMIN))
        .andExpect(redirectedUrl("/settlements/" + id + "/release"))
        .andExpect(
            flash()
                .attribute(
                    "error",
                    "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und"
                        + " erneut versuchen."));
  }

  @Test
  @DisplayName("F-46: a closed period is shown as closed; management sees no reopen form")
  void closedAndManagement() throws Exception {
    long id = period("RELEASED", true);
    mvc.perform(get("/settlements/{id}/release", id).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Freigabe Nr. 1 am 10.02.2026"),
                        not(containsString("Wieder öffnen")),
                        not(containsString("name=\"reason\"")))));

    jdbc.update("UPDATE settlement_period SET status = 'CLOSED' WHERE id = ?", id);
    entityManager.clear();
    mvc.perform(get("/settlements/{id}/release", id).with(ADMIN))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("<strong>Abgeschlossen.</strong>"),
                        not(containsString("<strong>Freigegeben.</strong>")),
                        containsString("Wieder öffnen"))));
  }

  @Test
  @DisplayName("UC-10 4b: without stored results a calculated period cannot be released")
  void calculatedWithoutResults() throws Exception {
    long id = period("CALCULATED", true);
    when(results.overview(id)).thenReturn(Optional.empty());
    mvc.perform(get("/settlements/{id}/release", id).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Für diese Periode liegt noch keine Berechnung vor."),
                        containsString("disabled=\"disabled\">Freigeben</button>"))));
  }

  @Test
  @DisplayName("UC-10: step 4 leads to step 5")
  void stepFourLinksToRelease() throws Exception {
    long id = period("CALCULATED", true);
    mvc.perform(get("/settlements/{id}/calculation", id).with(MANAGEMENT))
        .andExpect(
            content()
                .string(
                    containsString(
                        "href=\"/settlements/"
                            + id
                            + "/release\">Weiter zur Freigabe <span class=\"icon icon-chevron-right\" aria-hidden=\"true\"></span></a>")));
  }

  @Test
  @DisplayName("UC-10 5a: a clerk may not reopen a released period")
  void clerkMayNotReopen() throws Exception {
    long id = period("RELEASED", true);
    mvc.perform(
            post("/settlements/{id}/reopen", id)
                .param("reason", "x")
                .param("version", "1")
                .with(csrf())
                .with(CLERK))
        .andExpect(status().isForbidden());
    verify(release, never()).reopen(anyLong(), anyString(), anyLong());
  }

  @Test
  @DisplayName("UC-10: management sees every step read-only, without action buttons")
  void managementReadsAllSteps() throws Exception {
    long id = period("CALCULATED", true);
    mvc.perform(get("/settlements").param("property", String.valueOf(PROPERTY)).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Periode anlegen"))));
    for (String step : List.of("costs", "consumption", "calculation", "release")) {
      mvc.perform(get("/settlements/{id}/" + step, id).with(MANAGEMENT))
          .andExpect(status().isOk())
          .andExpect(
              content()
                  .string(
                      allOf(
                          not(containsString(">Freigeben</button>")),
                          not(containsString("Berechnen</button>")),
                          not(containsString("Bestätigung speichern")),
                          not(containsString("Wieder öffnen")),
                          not(containsString("data-confirm=\"Abrechnung")))));
    }
  }

  @Test
  @DisplayName("UC-10: management gets 403 on every action of the wizard")
  void managementForbiddenEverywhere() throws Exception {
    long id = period("CALCULATED", true);
    mvc.perform(
            post("/settlements")
                .param("property", String.valueOf(PROPERTY))
                .param("year", "2024")
                .with(csrf())
                .with(MANAGEMENT))
        .andExpect(status().isForbidden());
    for (String action : List.of("precheck", "calculation", "release", "reopen")) {
      mvc.perform(
              post("/settlements/{id}/" + action, id)
                  .param("version", "1")
                  .param("reason", "x")
                  .with(csrf())
                  .with(MANAGEMENT))
          .andExpect(status().isForbidden());
    }
    verify(release, never()).release(anyLong(), anyLong());
  }
}
