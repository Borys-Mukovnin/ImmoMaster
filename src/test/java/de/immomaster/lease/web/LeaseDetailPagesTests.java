package de.immomaster.lease.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.ConditionPeriodDetails;
import de.immomaster.lease.LeaseService;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-11, UC-05: lease detail page and the form "Änderung ab Datum" on {@code condition-change.sql}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/condition-change.sql")
class LeaseDetailPagesTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long MIETER12 = 8431;
  private static final long DRAFT = 8433;
  private static final long PROPERTY = 8401;

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired LeaseService leases;

  @MockitoBean(answers = Answers.CALLS_REAL_METHODS)
  SettlementLock lock;

  private long version() {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, MIETER12);
  }

  private MockHttpServletRequestBuilder change(long version, String baseRent, String household) {
    return post("/leases/{id}/conditions", MIETER12)
        .with(CLERK)
        .with(csrf())
        .param("version", String.valueOf(version))
        .param("validFrom", "2025-11-01")
        .param("reason", "RENT_INCREASE")
        .param("baseRent", baseRent)
        .param("additionalRents[8452]", "40,00")
        .param("prepaymentOperating", "150,00")
        .param("prepaymentHeating", "90,00")
        .param("prepaymentUtilities", "")
        .param("householdSize", household);
  }

  @Test
  @DisplayName("F-11: the detail page shows the current conditions with derived values")
  void detailShowsCurrentConditions() throws Exception {
    mvc.perform(get("/leases/{id}", MIETER12).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Aktuelle Konditionen"),
                        containsString("Mieter12"),
                        containsString("W12"),
                        containsString("360,00 €"),
                        containsString("240,00 €"),
                        containsString("640,00 €"),
                        containsString("6,00 €"),
                        containsString("Neuvertrag"),
                        not(containsString("Änderung ab Datum</a>")))));
  }

  @Test
  @DisplayName("UC-05: clerks get the change button and a form prefilled with the values in force")
  void formIsPrefilled() throws Exception {
    mvc.perform(get("/leases/{id}", MIETER12).with(CLERK))
        .andExpect(content().string(containsString("Änderung ab Datum</a>")));
    mvc.perform(
            get("/leases/{id}/conditions/new", MIETER12)
                .with(CLERK)
                .param("validFrom", "2025-11-01"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("value=\"2025-11-01\""),
                        containsString("value=\"360,00\""),
                        containsString("Zusatzmiete GA_12"),
                        containsString("value=\"40,00\""),
                        containsString("value=\"150,00\""),
                        containsString("Mieterhöhung"),
                        containsString("Vorauszahlungsanpassung"),
                        not(containsString("Zusatzmiete SP_12")))));
  }

  @Test
  @DisplayName("UC-05, T-17: saving the form creates the new period and shows it")
  void saveCreatesPeriod() throws Exception {
    mvc.perform(change(version(), "385,00", "2"))
        .andExpect(redirectedUrl("/leases/" + MIETER12))
        .andExpect(flash().attribute("success", "Konditionen ab 01.11.2025 gespeichert."));
    em.flush();
    em.clear();

    List<ConditionPeriodDetails> history = leases.conditionHistory(MIETER12);
    assertThat(history).hasSize(2);
    assertThat(history.get(1).baseRent()).isEqualTo(Money.of("385"));
    assertThat(history.get(1).prepayments()).hasSize(2);

    mvc.perform(get("/leases/{id}", MIETER12).with(CLERK))
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("01.01.2025 – 31.10.2025"),
                        containsString("01.11.2025 – unbefristet"),
                        containsString("360,00 €"),
                        containsString("385,00 €"),
                        containsString("Mieterhöhung"))));
  }

  @Test
  @DisplayName("BR-09: amounts are read in German notation; a dot separates thousands")
  void germanAmounts() throws Exception {
    mvc.perform(change(version(), "1.200", "2")).andExpect(status().is3xxRedirection());
    em.flush();
    em.clear();
    assertThat(leases.conditionHistory(MIETER12).get(1).baseRent()).isEqualTo(Money.of("1200"));

    mvc.perform(change(version(), "1.234,56", "2")).andExpect(status().is3xxRedirection());
    em.flush();
    em.clear();
    assertThat(leases.conditionHistory(MIETER12).get(1).baseRent()).isEqualTo(Money.of("1234.56"));
  }

  @Test
  @DisplayName("BR-09: more than two decimals, exponents and negative amounts are field errors")
  void malformedAmounts() throws Exception {
    for (String amount : List.of("385,001", "1e3", "385.5", "-10,00")) {
      mvc.perform(change(version(), amount, "2"))
          .andExpect(status().isOk())
          .andExpect(content().string(containsString("id=\"baseRent-error\"")))
          .andExpect(content().string(containsString("is-invalid")));
    }
    assertThat(leases.conditionHistory(MIETER12)).hasSize(1);
  }

  @Test
  @DisplayName("UC-05: a missing or unknown reason gets a German message")
  void reasonRequired() throws Exception {
    mvc.perform(change(version(), "385,00", "2").param("reason", "BOGUS"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte den Grund der Änderung wählen.")));
  }

  @Test
  @DisplayName("UC-05: a date outside the lease term loads the first day's values with a hint")
  void dateOutsideTerm() throws Exception {
    mvc.perform(
            get("/leases/{id}/conditions/new", MIETER12)
                .with(CLERK)
                .param("validFrom", "2020-01-01"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("außerhalb der Vertragslaufzeit")));
  }

  @Test
  @DisplayName("T-25, F-85: the second of two concurrent saves gets the common hint")
  void concurrentChangeShowsHint() throws Exception {
    long loaded = version();
    mvc.perform(change(loaded, "385,00", "2")).andExpect(status().is3xxRedirection());
    em.flush();
    em.clear();

    mvc.perform(change(loaded, "400,00", "2"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("zwischenzeitlich"),
                        containsString("Aktuellen Stand neu laden"))));
  }

  @Test
  @DisplayName("BR-09: an unreadable amount is shown at its field")
  void unreadableAmount() throws Exception {
    mvc.perform(change(version(), "drei", "2"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte einen Betrag wie 1.234,56 eingeben")));
  }

  @Test
  @DisplayName("BR-09: household size 0 is saved with a hint")
  void householdZeroWarns() throws Exception {
    mvc.perform(change(version(), "360,00", "0"))
        .andExpect(redirectedUrl("/leases/" + MIETER12))
        .andExpect(flash().attributeExists("warnings"));
  }

  @Test
  @DisplayName("BR-08: a change in a released period is rejected with a message")
  void releasedPeriodShowsMessage() throws Exception {
    when(lock.isLocked(eq(PROPERTY), any(DateRange.class))).thenReturn(true);

    mvc.perform(change(version(), "385,00", "2"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("durch eine freigegebene Abrechnung gesperrt")));
    em.flush();
    em.clear();
    assertThat(leases.conditionHistory(MIETER12)).hasSize(1);
  }

  @Test
  @DisplayName("F-11: management may not open or send the change form")
  void managementDenied() throws Exception {
    mvc.perform(get("/leases/{id}/conditions/new", MIETER12).with(MANAGEMENT))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/leases/{id}/conditions", MIETER12)
                .with(MANAGEMENT)
                .with(csrf())
                .param("version", "0"))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("F-11: drafts have no change form")
  void draftHasNoForm() throws Exception {
    mvc.perform(get("/leases/{id}/conditions/new", DRAFT).with(CLERK))
        .andExpect(status().isNotFound());
    mvc.perform(get("/leases/{id}", DRAFT).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Entwurf")));
  }

  @Test
  @DisplayName("F-11: an unknown lease is not found")
  void unknownLease() throws Exception {
    mvc.perform(get("/leases/{id}", 999_999).with(CLERK)).andExpect(status().isNotFound());
  }
}
