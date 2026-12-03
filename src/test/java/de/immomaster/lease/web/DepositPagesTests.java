package de.immomaster.lease.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.lease.DepositService;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** F-14, BR-05, T-22: deposit form and the deposit on the lease detail page. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/lease/deposit.sql")
class DepositPagesTests {

  private static final RequestPostProcessor CLERK = user("c").roles("CLERK");
  private static final RequestPostProcessor MANAGEMENT = user("m").roles("MANAGEMENT");
  private static final long RESIDENTIAL = 7731;
  private static final long DRAFT = 7733;
  private static final long WITH_DEPOSIT = 7734;

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired DepositService deposits;

  private long version(long leaseId) {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = ?", Long.class, leaseId);
  }

  private MockHttpServletRequestBuilder save(String amount, String reason) {
    return post("/leases/{id}/deposit", RESIDENTIAL)
        .with(CLERK)
        .with(csrf())
        .param("version", String.valueOf(version(RESIDENTIAL)))
        .param("depositType", "CASH")
        .param("amount", amount)
        .param("excessReason", reason)
        .param("payments[0].receivedOn", "2025-01-01")
        .param("payments[0].amount", "500,00")
        .param("payments[1].receivedOn", "")
        .param("payments[1].amount", "")
        .param("refundDate", "")
        .param("refundAmount", "")
        .param("offsetNote", "");
  }

  @Test
  @DisplayName("F-14: the form shows the limit, the types and free rows for instalments")
  void emptyForm() throws Exception {
    mvc.perform(get("/leases/{id}/deposit", RESIDENTIAL).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("1.500,00 €"),
                        containsString("Barkaution"),
                        containsString("Kautionskonto"),
                        containsString("Bürgschaft"),
                        containsString("payments[2].amount"))));
  }

  @Test
  @DisplayName("T-22: 1.500,00 € is saved without a hint and shown on the detail page")
  void atLimit() throws Exception {
    mvc.perform(save("1.500,00", ""))
        .andExpect(redirectedUrl("/leases/" + RESIDENTIAL))
        .andExpect(flash().attribute("success", "Kaution gespeichert."))
        .andExpect(flash().attributeCount(1));
    em.flush();
    em.clear();
    mvc.perform(get("/leases/{id}", RESIDENTIAL).with(MANAGEMENT))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Barkaution"),
                        containsString("01.01.2025: 500,00 €"),
                        not(containsString("Kaution bearbeiten")))));
  }

  @Test
  @DisplayName("T-22, BR-05: 1.800,00 € without reason shows the warning at the reason field")
  void aboveLimitWithoutReason() throws Exception {
    mvc.perform(save("1.800,00", ""))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("übersteigt 3 Nettokaltmieten (1.500,00 €"),
                        containsString("Speichern ist nur mit Begründung möglich."),
                        containsString("is-invalid"))));
    em.flush();
    em.clear();
    assertThat(deposits.deposit(RESIDENTIAL)).isEmpty();
  }

  @Test
  @DisplayName("T-22, BR-05: 1.800,00 € with reason is saved and the warning is shown")
  void aboveLimitWithReason() throws Exception {
    mvc.perform(save("1.800,00", "Vereinbart wegen Einbauküche"))
        .andExpect(redirectedUrl("/leases/" + RESIDENTIAL))
        .andExpect(
            flash()
                .attribute(
                    "warnings",
                    List.of(
                        "Hinweis: Die Kaution von 1.800,00 € übersteigt 3 Nettokaltmieten"
                            + " (1.500,00 €, § 551 Abs. 1 BGB). Gespeichert mit Begründung.")));
    em.flush();
    em.clear();
    assertThat(deposits.deposit(RESIDENTIAL).orElseThrow().amount()).isEqualTo(Money.of("1800"));
  }

  @Test
  @DisplayName("F-14: unreadable amounts and dates are shown at their fields")
  void fieldErrors() throws Exception {
    mvc.perform(
            save("viel", "")
                .param("payments[1].receivedOn", "gestern")
                .param("payments[1].amount", "100"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("Bitte die markierten Felder prüfen."),
                        containsString("Bitte einen Betrag wie 1.234,56 eingeben"),
                        containsString("Bitte ein gültiges Datum eingeben."))));
  }

  @Test
  @DisplayName("F-14: the form is prefilled with the stored deposit and its payments")
  void prefilled() throws Exception {
    mvc.perform(get("/leases/{id}/deposit", WITH_DEPOSIT).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    allOf(
                        containsString("value=\"2100,00\""),
                        containsString("value=\"2025-02-01\""),
                        containsString("value=\"700,00\""))));
    mvc.perform(get("/leases/{id}", WITH_DEPOSIT).with(CLERK))
        .andExpect(content().string(containsString("Kaution bearbeiten")));
  }

  @Test
  @DisplayName("F-14: management may not open or send the deposit form; drafts have none")
  void accessRules() throws Exception {
    mvc.perform(get("/leases/{id}/deposit", RESIDENTIAL).with(MANAGEMENT))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/leases/{id}/deposit", RESIDENTIAL)
                .with(MANAGEMENT)
                .with(csrf())
                .param("version", "0"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/leases/{id}/deposit", DRAFT).with(CLERK)).andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("F-82: anonymized leases have no deposit form and no edit button")
  void anonymizedHasNoForm() throws Exception {
    jdbc.update("UPDATE lease SET anonymized_on = '2026-01-01' WHERE id = ?", WITH_DEPOSIT);
    mvc.perform(get("/leases/{id}/deposit", WITH_DEPOSIT).with(CLERK))
        .andExpect(status().isNotFound());
    mvc.perform(get("/leases/{id}", WITH_DEPOSIT).with(CLERK))
        .andExpect(status().isOk())
        .andExpect(content().string(not(containsString("Kaution bearbeiten"))));
  }
}
