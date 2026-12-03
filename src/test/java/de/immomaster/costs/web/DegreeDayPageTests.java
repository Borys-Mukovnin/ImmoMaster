package de.immomaster.costs.web;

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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** F-37, BR-07: degree-day page. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class DegreeDayPageTests {

  private static final List<String> TABLE =
      List.of("170", "150", "130", "80", "40", "14", "13", "13", "30", "80", "120", "160");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM degree_day_factor");
  }

  private static MockHttpServletRequestBuilder saveRequest(String year, List<String> values) {
    MockHttpServletRequestBuilder request =
        post("/costs/degree-days").with(csrf()).param("validFromYear", year);
    for (int i = 0; i < values.size(); i++) {
      request.param("perMille[" + i + "]", values.get(i));
    }
    return request;
  }

  @Test
  @DisplayName("F-37: a clerk saves a table and sees it with sum 1,000")
  void clerkSavesTable() throws Exception {
    mvc.perform(saveRequest("2025", TABLE).with(user("c").roles("CLERK")))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/costs/degree-days?year=2025"))
        .andExpect(flash().attribute("success", containsString("2025")));
    mvc.perform(get("/costs/degree-days").with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Gradtagtabelle")))
        .andExpect(content().string(containsString("Dezember")))
        .andExpect(content().string(containsString("value=\"170\"")))
        .andExpect(content().string(containsString(">1.000<")));
  }

  @Test
  @DisplayName("BR-07: a wrong sum is rejected and shown with a German message, nothing is stored")
  void wrongSum() throws Exception {
    List<String> wrong = new java.util.ArrayList<>(TABLE);
    wrong.set(0, "100");
    mvc.perform(saveRequest("2025", wrong).with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("genau 1.000")))
        .andExpect(content().string(containsString("value=\"100\"")));
    mvc.perform(saveRequest("", TABLE).with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Gültigkeitsjahr")));
    mvc.perform(get("/costs/degree-days").with(user("c").roles("CLERK")))
        .andExpect(content().string(containsString("noch keine Tabelle")));
  }

  /** A table from 2020 whose January value (100) differs from the 2025 table (170). */
  private static final List<String> TABLE_2020 =
      List.of("100", "100", "80", "80", "80", "80", "80", "80", "80", "80", "80", "80");

  @Test
  @DisplayName("F-37: a new validity year is prefilled with the table that applies until then")
  void prefillNewYear() throws Exception {
    mvc.perform(saveRequest("2020", TABLE_2020).with(user("a").roles("ADMIN")));
    mvc.perform(saveRequest("2025", TABLE).with(user("a").roles("ADMIN")));
    // 2023 lies between the 2020 and 2025 tables: its predecessor is 2020
    mvc.perform(get("/costs/degree-days").param("year", "2023").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("value=\"2023\"")))
        .andExpect(content().string(containsString("value=\"100\"")))
        .andExpect(content().string(not(containsString("value=\"170\""))));
    // after the newest table: prefilled with 2025
    mvc.perform(get("/costs/degree-days").param("year", "2026").with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("value=\"2026\"")))
        .andExpect(content().string(containsString("value=\"170\"")));
  }

  @Test
  @DisplayName("F-85: saving a table someone else saved in the meantime shows the German note")
  void concurrentSave() throws Exception {
    mvc.perform(saveRequest("2025", TABLE).with(user("a").roles("ADMIN")));
    // the form of the second user still carries no version (it was opened as a new year)
    mvc.perform(saveRequest("2025", TABLE).with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")));
  }

  @Test
  @DisplayName("BR-11/3.5: invalid numbers lead to a German message on the form, not an error page")
  void invalidNumbers() throws Exception {
    List<String> bad = new java.util.ArrayList<>(TABLE);
    bad.set(0, "abc");
    mvc.perform(saveRequest("2025", bad).with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("gültige Zahlen")));
    mvc.perform(get("/costs/degree-days").param("year", "abc").with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("gültiges Jahr")));
  }

  @Test
  @DisplayName("3.3.1: management sees German numbers without form controls and gets 403 on save")
  void managementReadOnly() throws Exception {
    List<String> withHalves = new java.util.ArrayList<>(TABLE);
    withHalves.set(5, "13.5");
    withHalves.set(6, "13.5");
    mvc.perform(saveRequest("2025", withHalves).with(user("a").roles("ADMIN")));
    mvc.perform(get("/costs/degree-days").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("13,5")))
        .andExpect(content().string(containsString(">1.000<")))
        .andExpect(content().string(not(containsString("Speichern"))))
        .andExpect(content().string(not(containsString("type=\"number\""))));
    // a year without its own table: the applying table, clearly labelled
    mvc.perform(get("/costs/degree-days").param("year", "2030").with(user("m").roles("MANAGEMENT")))
        .andExpect(content().string(containsString("es gilt die Tabelle ab 2025")));
    mvc.perform(saveRequest("2025", TABLE).with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("F-37: the edit form carries the CSRF token")
  void csrfToken() throws Exception {
    mvc.perform(get("/costs/degree-days").with(user("c").roles("CLERK")))
        .andExpect(content().string(PageMatchers.postFormWithCsrf("/costs/degree-days")));
  }

  @Test
  @DisplayName("F-37: the page requires a login")
  void requiresLogin() throws Exception {
    mvc.perform(get("/costs/degree-days")).andExpect(status().is3xxRedirection());
  }
}
