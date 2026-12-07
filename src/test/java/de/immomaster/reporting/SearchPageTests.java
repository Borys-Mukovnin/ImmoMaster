package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.DeletionTestData;
import java.time.LocalDate;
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

/** 3.5: the global search for persons, leases and units. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class SearchPageTests {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  private long property;
  private long person;
  private long lease;

  @BeforeEach
  void setUp() {
    DeletionTestData data = new DeletionTestData(jdbc);
    property = data.property("Suchhaus 7");
    person = data.person("Qzsuchmann");
    lease = data.lease(property, "V-QZS-001", LocalDate.of(2024, 1, 1), null, person);
  }

  private String search(String query, String role) throws Exception {
    return mvc.perform(get("/search").param("q", query).with(user("x").roles(role)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  @ParameterizedTest
  @ValueSource(strings = {"ADMIN", "CLERK", "MANAGEMENT"})
  @DisplayName("3.5: a person name finds the person, with a link to the person page")
  void findsPerson(String role) throws Exception {
    assertThat(search("qzsuch", role))
        .contains("Personen", "Qzsuchmann", "/persons/" + person)
        .doesNotContain("IBAN");
  }

  @Test
  @DisplayName("3.5: a lease number finds the lease, with its property")
  void findsLease() throws Exception {
    assertThat(search(" v-qzs-001 ", "CLERK"))
        .contains("Verträge", "V-QZS-001", "/leases/" + lease, "Suchhaus 7");
  }

  @Test
  @DisplayName("3.5: a unit code finds the unit, with its property")
  void findsUnit() throws Exception {
    long unit =
        jdbc.queryForObject("SELECT id FROM rental_unit WHERE code = 'V-QZS-001'", Long.class);

    assertThat(search("QZS-0", "MANAGEMENT"))
        .contains("Einheiten", "/units/" + unit, "Suchhaus 7")
        .as("only part of the number: no lease hit")
        .doesNotContain("/leases/" + lease);
  }

  @Test
  @DisplayName("3.5: a blank query asks for input, an unknown one says nothing was found")
  void blankAndUnknown() throws Exception {
    assertThat(search("   ", "CLERK")).contains("Bitte geben Sie einen Namen");
    assertThat(search("gibt-es-sicher-nicht", "CLERK"))
        .contains("Zu „gibt-es-sicher-nicht“ wurde nichts gefunden.");
  }

  @Test
  @DisplayName("3.5: more than 25 hits list 25 and ask for a more precise search")
  void limitsHits() throws Exception {
    for (int i = 1; i <= 26; i++) {
      jdbc.update(
          "INSERT INTO rental_unit (property_id, code, unit_type) VALUES (?, ?, 'GARAGE')",
          property,
          "QZG-%02d".formatted(i));
    }

    String html = search("QZG-", "CLERK");

    assertThat(html)
        .contains("QZG-01", "QZG-25", "Mehr als 25 Einheiten gefunden.")
        .doesNotContain("QZG-26");
  }

  @Test
  @DisplayName("3.5: the search needs a login")
  void needsLogin() throws Exception {
    mvc.perform(get("/search").param("q", "x")).andExpect(status().is3xxRedirection());
  }
}
