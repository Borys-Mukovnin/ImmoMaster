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
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** E-19: allocation key page. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AllocationKeyPageTests {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  private long mseId() {
    return jdbc.queryForObject("SELECT id FROM allocation_key WHERE code = 'MSE'", Long.class);
  }

  private long mseVersion() {
    return jdbc.queryForObject("SELECT version FROM allocation_key WHERE code = 'MSE'", Long.class);
  }

  @Test
  @DisplayName("E-19: the page lists code, method, name and description of all keys")
  void list() throws Exception {
    mvc.perform(get("/costs/allocation-keys").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Umlageschlüssel")))
        .andExpect(content().string(containsString("Mischschlüssel Fläche/Personen")))
        .andExpect(content().string(containsString("Je angefangene 15 m²")))
        .andExpect(content().string(containsString("FEST")))
        .andExpect(content().string(containsString("Bearbeiten")));
    mvc.perform(get("/costs").with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("/costs/allocation-keys")));
  }

  @Test
  @DisplayName("E-19: admin edits name and description; code and method are shown as fixed")
  void edit() throws Exception {
    long id = mseId();
    mvc.perform(
            get("/costs/allocation-keys")
                .param("edit", String.valueOf(id))
                .with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Umlageschlüssel bearbeiten")))
        .andExpect(content().string(containsString("nicht änderbar")))
        .andExpect(content().string(PageMatchers.postFormWithCsrf("/costs/allocation-keys/" + id)));
    mvc.perform(
            post("/costs/allocation-keys/" + id)
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "MSE – Mischschlüssel Fläche/Personen")
                .param("description", "Fläche und Personen gemischt")
                .param("version", String.valueOf(mseVersion())))
        .andExpect(redirectedUrl("/costs/allocation-keys"))
        .andExpect(flash().attribute("success", containsString("MSE")));
    mvc.perform(get("/costs/allocation-keys").with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("MSE – Mischschlüssel Fläche/Personen")))
        .andExpect(content().string(containsString("Fläche und Personen gemischt")));
    assertCodeAndMethodUnchanged();
  }

  private void assertCodeAndMethodUnchanged() {
    em.flush();
    org.assertj.core.api.Assertions.assertThat(
            jdbc.queryForObject(
                "SELECT allocation_method FROM allocation_key WHERE id = ?", String.class, mseId()))
        .isEqualTo("MSE");
  }

  @Test
  @DisplayName("E-19: an empty name is shown as a German message on the form")
  void validation() throws Exception {
    mvc.perform(
            post("/costs/allocation-keys/" + mseId())
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", " ")
                .param("version", String.valueOf(mseVersion())))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Bitte eine Bezeichnung")));
  }

  @Test
  @DisplayName("F-85: saving with an outdated version shows the German note")
  void staleVersion() throws Exception {
    long id = mseId();
    long version = mseVersion();
    mvc.perform(
            post("/costs/allocation-keys/" + id)
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Mischschlüssel A")
                .param("version", String.valueOf(version)))
        .andExpect(redirectedUrl("/costs/allocation-keys"));
    em.flush(); // the first save reaches the database before the second user saves
    mvc.perform(
            post("/costs/allocation-keys/" + id)
                .with(csrf())
                .with(user("b").roles("ADMIN"))
                .param("name", "Mischschlüssel B")
                .param("version", String.valueOf(version)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")))
        .andExpect(content().string(containsString("neu laden")));
  }

  @Test
  @DisplayName("E-19: saving an unknown key redirects with a message")
  void unknownKey() throws Exception {
    mvc.perform(
            post("/costs/allocation-keys/999999")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Irgendwas")
                .param("version", "0"))
        .andExpect(redirectedUrl("/costs/allocation-keys"))
        .andExpect(flash().attribute("error", containsString("nicht gefunden")));
    mvc.perform(get("/costs/allocation-keys").param("edit", "abc").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("nicht gefunden")));
  }

  @Test
  @DisplayName("E-19: clerk and management see the keys read-only and get 403 on POST")
  void readOnlyForClerkAndManagement() throws Exception {
    for (String role : new String[] {"CLERK", "MANAGEMENT"}) {
      mvc.perform(
              get("/costs/allocation-keys")
                  .param("edit", String.valueOf(mseId()))
                  .with(user("u").roles(role)))
          .andExpect(status().isOk())
          .andExpect(content().string(containsString("Mischschlüssel Fläche/Personen")))
          .andExpect(content().string(not(containsString("Bearbeiten"))))
          .andExpect(content().string(not(containsString("Umlageschlüssel bearbeiten"))))
          .andExpect(content().string(not(containsString("action=\"/costs/allocation-keys/"))));
      mvc.perform(
              post("/costs/allocation-keys/" + mseId())
                  .with(csrf())
                  .with(user("u").roles(role))
                  .param("name", "Neu")
                  .param("version", String.valueOf(mseVersion())))
          .andExpect(status().isForbidden());
    }
    mvc.perform(get("/costs/allocation-keys")).andExpect(status().is3xxRedirection());
  }
}
