package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** F-82, UC-15: deletion run page for administrators. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DeletionRunPageTests {

  private static final LocalDate START = LocalDate.of(2015, 1, 1);
  private static final LocalDate END = LocalDate.of(2020, 6, 30);

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  private DeletionTestData data;
  private long property;

  @BeforeEach
  void setUp() {
    data = new DeletionTestData(jdbc);
    property = data.property("Löschhaus");
    data.period(property, 2020, "RELEASED", "2021-04-10T09:00:00Z");
  }

  private void detect(String message) throws Exception {
    mvc.perform(post("/admin/deletions/detect").with(user("chef").roles("ADMIN")).with(csrf()))
        .andExpect(redirectedUrl("/admin/deletions"))
        .andExpect(flash().attribute("success", message));
    em.flush();
    em.clear();
  }

  private String page(String query) throws Exception {
    return mvc.perform(get("/admin/deletions" + query).with(user("chef").roles("ADMIN")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLERK", "MANAGEMENT"})
  @DisplayName("F-82/F-80: only ADMIN may open the page, detect, confirm and cancel")
  void restrictsToAdmins(String role) throws Exception {
    mvc.perform(get("/admin/deletions").with(user("x").roles(role)))
        .andExpect(status().isForbidden());
    for (String action : List.of("detect", "1/confirm", "1/cancel")) {
      mvc.perform(
              post("/admin/deletions/" + action)
                  .param("version", "0")
                  .with(user("x").roles(role))
                  .with(csrf()))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  @DisplayName("F-82: without candidates the page says so and no run is created")
  void emptyState() throws Exception {
    detect("Geprüft: Zurzeit ist niemand fällig.");

    assertThat(page(""))
        .contains("Es gibt keine offene Vorschlagsliste", "Jetzt prüfen")
        .contains("Es gibt noch keine abgeschlossenen Läufe");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_run", Long.class)).isZero();
  }

  @Test
  @DisplayName("F-82/UC-15: the list shows current name, lease, lease end, last release, due since")
  void showsProposals() throws Exception {
    long person = data.person("Mieter11");
    data.lease(property, "V-DEL-11", START, END, person);

    detect("Geprüft: 1 Person ist fällig.");

    assertThat(page(""))
        .contains("Mieter11", "/persons/" + person, "V-DEL-11")
        .contains("30.06.2020", "10.04.2021", "10.04.2023")
        .doesNotContain("Guthaben", "Vertrag bleibt erhalten");

    jdbc.update("UPDATE person SET last_name = 'Umbenannt' WHERE id = ?", person);
    em.clear();
    assertThat(page("")).contains("Umbenannt").doesNotContain("Mieter11");
  }

  @Test
  @DisplayName("F-82/F-64/UC-15: the dashboard alerts the administrator to the proposal list")
  void alertsAdministrator() throws Exception {
    data.lease(property, "V-DEL-11", START, END, data.person("Mieter11"));

    detect("Geprüft: 1 Person ist fällig.");

    assertThat(
            mvc.perform(get("/dashboard").with(user("chef").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString())
        .contains("Löschvorschlag vom", "/admin/deletions");
  }

  @Test
  @DisplayName("F-82: the list shows a remaining credit, so the refund can be checked")
  void showsCredit() throws Exception {
    long lease = data.lease(property, "V-DEL-11", START, END, data.person("Mieter11"));
    data.payment(lease, LocalDate.of(2020, 7, 1), "12.50");

    detect("Geprüft: 1 Person ist fällig.");

    assertThat(page(""))
        .contains("Guthaben 12,50", "/ledger/leases/" + lease)
        .contains(
            "Ein Guthaben blockiert die Löschung nicht; bitte vor dem Bestätigen prüfen, ob es erstattet wurde.");
  }

  @Test
  @DisplayName("F-82/T-24: the list warns about a settlement letter that was never created")
  void warnsAboutMissingLetter() throws Exception {
    long lease = data.lease(property, "V-DEL-11", START, END, data.person("Mieter11"));
    data.partySettlement(property, 2020, lease, null);
    detect("Geprüft: 1 Person ist fällig.");
    assertThat(page("")).contains("Schreiben fehlt: 2020", "Zu 1 Person gibt es Hinweise.");

    jdbc.update(
        "UPDATE party_settlement SET pdf_path = 'settlement/1.pdf', letter_version = 1"
            + " WHERE lease_id = ?",
        lease);
    em.clear();
    assertThat(page("")).doesNotContain("Schreiben fehlt", "gibt es Hinweise");
  }

  @Test
  @DisplayName("F-82: confirming asks first and tells the admin to export account statements")
  void asksBeforeConfirming() throws Exception {
    data.lease(property, "V-DEL-11", START, END, data.person("Mieter11"));
    detect("Geprüft: 1 Person ist fällig.");

    assertThat(page(""))
        .contains(
            "data-confirm=\"Personendaten endgültig anonymisieren (1 Person, davon 0 mit Hinweisen)?")
        .contains("Haben Sie alle Kontoauszüge exportiert")
        .contains("data-confirm=\"Vorschlagsliste verwerfen?");
  }

  @Test
  @DisplayName("F-82: the list marks a lease that stays because of another party")
  void marksSharedLease() throws Exception {
    long partner = data.person("Partner");
    data.lease(property, "V-DEL-11", START, END, data.person("Mieter11"), partner);
    data.lease(property, "V-DEL-12", END.plusDays(1), null, partner);

    detect("Geprüft: 1 Person ist fällig.");

    assertThat(page("")).contains("Vertrag bleibt erhalten").doesNotContain("V-DEL-12");
  }

  @Test
  @DisplayName("F-82/3.5: the list has 25 persons per page")
  void paginates() throws Exception {
    for (int i = 1; i <= 26; i++) {
      data.lease(property, "V-DEL-" + i, START, END, data.person("Person-%02d-X".formatted(i)));
    }

    long last =
        jdbc.queryForObject("SELECT id FROM lease WHERE lease_number = 'V-DEL-26'", Long.class);
    data.payment(last, END, "12.50");

    detect("Geprüft: 26 Personen sind fällig.");

    assertThat(page(""))
        .contains("Person-01-X", "Person-25-X")
        .doesNotContain("Person-26-X")
        .as("the hint on page 2 is announced next to the buttons")
        .contains("Zu 1 Person gibt es Hinweise.");
    assertThat(page("?page=1")).contains("Person-26-X").doesNotContain("Person-25-X");
  }

  @Test
  @DisplayName("F-82: an invalid retention parameter is shown as an error")
  void showsParameterError() throws Exception {
    jdbc.update(
        "UPDATE system_parameter SET param_value = 'x'"
            + " WHERE param_key = 'admin.retention.person-months'");

    mvc.perform(post("/admin/deletions/detect").with(user("chef").roles("ADMIN")).with(csrf()))
        .andExpect(redirectedUrl("/admin/deletions"))
        .andExpect(flash().attributeExists("error"));
  }

  @Test
  @DisplayName("F-82: the history shows decided runs, newest first")
  void showsHistory() throws Exception {
    jdbc.update(
        "INSERT INTO deletion_run (detected_at, status, confirmed_at, confirmed_by, affected_count,"
            + " details) VALUES"
            + " ('2026-10-01T02:00:00Z', 'EXECUTED', '2026-10-02T07:15:00Z', 'chefin', 1,"
            + " '{\"proposals\": [{\"personId\": 1, \"leaseIds\": [2], \"dueSince\": \"2026-09-15\"}]}'),"
            + " ('2026-11-01T03:00:00Z', 'CANCELLED', NULL, NULL, 0, NULL)");

    String html = page("");

    assertThat(html)
        .contains("01.10.2026 04:00", "Ausgeführt", "02.10.2026 09:15", "chefin")
        .contains("01.11.2026 04:00", "Entfallen (niemand mehr fällig)");
    assertThat(html.indexOf("01.11.2026 04:00")).isLessThan(html.indexOf("01.10.2026 04:00"));
  }
}
