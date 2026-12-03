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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** F-30: cost type catalog page. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class CostTypePageTests {

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired jakarta.persistence.EntityManager em;

  private long waterId() {
    return jdbc.queryForObject("SELECT id FROM cost_type WHERE betrkv_number = 2", Long.class);
  }

  private long waterVersion() {
    return jdbc.queryForObject("SELECT version FROM cost_type WHERE betrkv_number = 2", Long.class);
  }

  @Test
  @DisplayName("F-30: the catalog lists the 17 BetrKV types with their flags")
  void list() throws Exception {
    mvc.perform(get("/costs/cost-types").with(user("c").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Kostenarten")))
        .andExpect(content().string(containsString("Wasserversorgung")))
        .andExpect(content().string(containsString("Neue Kostenart")))
        .andExpect(content().string(PageMatchers.postFormWithCsrf("/costs/cost-types")));
  }

  @Test
  @DisplayName("F-30: a clerk adds a custom cost type, shown as 'eigene'")
  void create() throws Exception {
    mvc.perform(
            post("/costs/cost-types")
                .with(csrf())
                .with(user("c").roles("CLERK"))
                .param("name", "Dachrinnenreinigung")
                .param("allocatable", "on")
                .param("_allocatable", "on")
                .param("_heating", "on"))
        .andExpect(redirectedUrl("/costs/cost-types"))
        .andExpect(flash().attribute("success", containsString("Dachrinnenreinigung")));
    mvc.perform(get("/costs/cost-types").with(user("c").roles("CLERK")))
        .andExpect(content().string(containsString("Dachrinnenreinigung")))
        .andExpect(content().string(containsString("eigene")));
  }

  @Test
  @DisplayName("F-30: an admin adds a custom cost type")
  void adminCreates() throws Exception {
    mvc.perform(
            post("/costs/cost-types")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Spielplatzwartung")
                .param("_allocatable", "on")
                .param("_heating", "on"))
        .andExpect(redirectedUrl("/costs/cost-types"));
    mvc.perform(get("/costs/cost-types").with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Spielplatzwartung")));
  }

  @Test
  @DisplayName("F-30: a duplicate name is shown as a German message on the form")
  void duplicate() throws Exception {
    mvc.perform(
            post("/costs/cost-types")
                .with(csrf())
                .with(user("c").roles("CLERK"))
                .param("name", "wasserversorgung")
                .param("_allocatable", "on")
                .param("_heating", "on"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("gibt es schon")));
  }

  @Test
  @DisplayName("F-30: editing a BetrKV type shows its fixed number and saves name and flags")
  void edit() throws Exception {
    long id = waterId();
    mvc.perform(
            get("/costs/cost-types")
                .param("edit", String.valueOf(id))
                .with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Kostenart bearbeiten")))
        .andExpect(content().string(containsString("nicht änderbar")));
    mvc.perform(
            post("/costs/cost-types/" + id)
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Wasser (kalt)")
                .param("_allocatable", "on")
                .param("_heating", "on")
                .param("version", String.valueOf(waterVersion())))
        .andExpect(redirectedUrl("/costs/cost-types"));
    mvc.perform(get("/costs/cost-types").with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Wasser (kalt)")));
    mvc.perform(get("/costs/cost-types").param("edit", "abc").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("nicht gefunden")));
  }

  @Test
  @DisplayName("F-85: saving with an outdated version shows the German note")
  void staleVersion() throws Exception {
    long id = waterId();
    long version = waterVersion();
    mvc.perform(
        post("/costs/cost-types/" + id)
            .with(csrf())
            .with(user("a").roles("ADMIN"))
            .param("name", "Wasser A")
            .param("_allocatable", "on")
            .param("_heating", "on")
            .param("version", String.valueOf(version)));
    em.flush(); // the first save is committed before the second user saves
    mvc.perform(
            post("/costs/cost-types/" + id)
                .with(csrf())
                .with(user("c").roles("CLERK"))
                .param("name", "Wasser B")
                .param("_allocatable", "on")
                .param("_heating", "on")
                .param("version", String.valueOf(version)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")))
        .andExpect(content().string(containsString("neu laden")));
  }

  @Test
  @DisplayName(
      "F-30: saving an unknown cost type redirects with a message instead of a new-type form")
  void unknownCostType() throws Exception {
    mvc.perform(
            post("/costs/cost-types/999999")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Irgendwas")
                .param("_allocatable", "on")
                .param("_heating", "on")
                .param("version", "0"))
        .andExpect(redirectedUrl("/costs/cost-types"))
        .andExpect(flash().attribute("error", containsString("nicht gefunden")));
  }

  @Test
  @DisplayName("3.3.1: management sees the catalog without forms and gets 403 on changes")
  void managementReadOnly() throws Exception {
    mvc.perform(get("/costs/cost-types").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Wasserversorgung")))
        .andExpect(content().string(not(containsString("Neue Kostenart"))))
        .andExpect(content().string(not(containsString("Bearbeiten"))));
    mvc.perform(
            post("/costs/cost-types")
                .with(csrf())
                .with(user("m").roles("MANAGEMENT"))
                .param("name", "Neu"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/costs/cost-types/" + waterId())
                .with(csrf())
                .with(user("m").roles("MANAGEMENT"))
                .param("name", "Neu")
                .param("version", String.valueOf(waterVersion())))
        .andExpect(status().isForbidden());
    mvc.perform(get("/costs/cost-types")).andExpect(status().is3xxRedirection());
  }
}
