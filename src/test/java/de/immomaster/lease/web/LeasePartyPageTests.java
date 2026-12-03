package de.immomaster.lease.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.lease.LeaseService;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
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
import org.springframework.transaction.annotation.Transactional;

/** F-12: page "Vertragsparteien ändern" on {@code party-change.sql}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql({"/lease/condition-change.sql", "/lease/party-change.sql"})
class LeasePartyPageTests {

  private static final String LEASE = "/leases/8441";
  private static final String PARTIES = LEASE + "/parties";

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;
  @Autowired LeaseService leases;

  @Test
  @DisplayName("F-12: the page lists the parties and finds persons to add")
  void show() throws Exception {
    assertThat(html(get(PARTIES), "CLERK"))
        .containsSubsequence("Cécile Mieter14a", "Hauptmieter", "01.01.2025", "2025-12-31")
        .containsSubsequence("Damiano Mieter14b", "Mitmieter")
        .doesNotContain("Hinzufügen</button>");
    assertThat(html(get(PARTIES).param("q", "neupartei"), "CLERK"))
        .contains("Nora Neupartei, Solingen", "Hinzufügen</button>");
    assertThat(html(get(PARTIES).param("q", "niemand"), "CLERK"))
        .contains("Keine Person gefunden.", "href=\"/persons/new\"");
  }

  @Test
  @DisplayName("F-12: adding a party leads back to the lease, which shows the history")
  void add() throws Exception {
    mvc.perform(add("8424", "2025-11-01", version()).with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(LEASE))
        .andExpect(flash().attribute("success", "Vertragspartei ab 01.11.2025 erfasst."))
        .andExpect(flash().attributeExists("warnings"));
    em.flush();
    em.clear();

    assertThat(html(get(LEASE), "MANAGEMENT"))
        .contains(
            "Damiano Mieter14b (Mitmieter, 01.01.2025 – 31.12.2025)",
            "Nora Neupartei (Mitmieter, 01.11.2025 – 31.12.2025)")
        .doesNotContain("Vertragsparteien ändern");
    assertThat(html(get(LEASE), "CLERK")).contains("href=\"" + PARTIES + "\"");
  }

  @Test
  @DisplayName("F-12: the end of a party is saved")
  void end() throws Exception {
    mvc.perform(end("8423", "2025-10-31", version()).with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(LEASE))
        .andExpect(flash().attribute("success", "Die Vertragspartei endet am 31.10.2025."));
  }

  @Test
  @DisplayName("F-12: an entry made by mistake is removed; a single party has no such button")
  void remove() throws Exception {
    assertThat(html(get(PARTIES), "CLERK")).contains("Entfernen</button>");
    assertThat(html(get("/leases/8431/parties"), "CLERK")).doesNotContain("Entfernen</button>");

    mvc.perform(remove(version()).with(user("c").roles("CLERK")))
        .andExpect(redirectedUrl(LEASE))
        .andExpect(flash().attribute("success", "Die Vertragspartei ist entfernt."));
  }

  @Test
  @DisplayName("T-32, BR-11: an end that is rejected stays in its row")
  void rejectedEndStays() throws Exception {
    assertThat(html(end("8423", "2026-10-31", version()), "CLERK"))
        .contains("muss innerhalb der Vertragslaufzeit liegen")
        .containsPattern(
            "<input type=\"date\" name=\"validTo\" class=\"[^\"]*is-invalid\""
                + "[^>]*value=\"2026-10-31\"")
        .containsOnlyOnce("is-invalid");
  }

  @Test
  @DisplayName("T-32, BR-11: errors are shown in German and the input stays")
  void errors() throws Exception {
    assertThat(html(add("8424", "2026-11-01", version()), "CLERK"))
        .contains("Das Datum „gültig ab“ muss innerhalb der Vertragslaufzeit liegen")
        .contains("value=\"2026-11-01\"")
        .containsPattern("value=\"8424\"\\s+selected=\"selected\"");
    assertThat(html(add("", "2025-11-01", version()), "CLERK")).contains("Bitte Person und Rolle");
    assertThat(html(add("8424", "31.02.2025", version()), "CLERK"))
        .contains("Bitte ein gültiges Datum angeben");
    assertThat(html(end("8423", "bald", version()), "CLERK"))
        .contains("Bitte ein gültiges Datum angeben");
  }

  @Test
  @DisplayName("F-85, T-25: a stale version shows the common hint and stays stale")
  void staleVersion() throws Exception {
    long stale = version() - 1;

    assertThat(html(add("8424", "2025-11-01", stale), "CLERK"))
        .contains("Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer geändert.")
        .contains("Aktuellen Stand neu laden", "name=\"version\" value=\"" + stale + "\"")
        .doesNotContain("name=\"version\" value=\"" + (stale + 1) + "\"");
  }

  @Test
  @DisplayName("3.3.1, T-26: MANAGEMENT gets 403; drafts and unknown leases have no such page")
  void access() throws Exception {
    for (var request :
        new MockHttpServletRequestBuilder[] {
          get(PARTIES), add("8424", "2025-11-01", 0), end("8423", "2025-10-31", 0), remove(0)
        }) {
      mvc.perform(request.with(user("m").roles("MANAGEMENT"))).andExpect(status().isForbidden());
    }
    for (String lease : new String[] {"8433", "99999999"}) {
      mvc.perform(get("/leases/" + lease + "/parties").with(user("c").roles("CLERK")))
          .andExpect(status().isNotFound());
    }
  }

  private static MockHttpServletRequestBuilder add(String person, String validFrom, long version) {
    return post(PARTIES)
        .with(csrf())
        .param("version", "" + version)
        .param("q", "neupartei")
        .param("personId", person)
        .param("role", "CO_TENANT")
        .param("validFrom", validFrom);
  }

  private static MockHttpServletRequestBuilder remove(long version) {
    return post(PARTIES + "/remove")
        .with(csrf())
        .param("version", "" + version)
        .param("personId", "8423")
        .param("validFrom", "2025-01-01");
  }

  private static MockHttpServletRequestBuilder end(String person, String validTo, long version) {
    return post(PARTIES + "/end")
        .with(csrf())
        .param("version", "" + version)
        .param("personId", person)
        .param("validFrom", "2025-01-01")
        .param("validTo", validTo);
  }

  private String html(MockHttpServletRequestBuilder request, String role) throws Exception {
    return mvc.perform(request.with(user("test").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  private long version() {
    return jdbc.queryForObject("SELECT version FROM lease WHERE id = 8441", Long.class);
  }
}
