package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.security.Role;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** F-80: user management and own password change pages. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class UserManagementPageTests {

  private static final String PASSWORD = "sehr-geheimes-pw-1";

  @Autowired MockMvc mvc;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager em;

  private long clerkId;

  @BeforeEach
  void setUp() {
    clerkId =
        users
            .saveAndFlush(
                new AppUser(
                    "page-clerk", passwordEncoder.encode(PASSWORD), "Paula Page", Role.CLERK, "t"))
            .getId();
  }

  private long version(long id) {
    em.flush();
    return jdbc.queryForObject("SELECT version FROM app_user WHERE id = ?", Long.class, id);
  }

  @Test
  @DisplayName("F-80: the admin area uses the shared layout and links to the user page")
  void adminIndex() throws Exception {
    mvc.perform(get("/admin").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("app-sidebar")))
        .andExpect(content().string(containsString("href=\"/admin/users\"")));
    mvc.perform(get("/admin/audit").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("app-sidebar")))
        .andExpect(content().string(containsString("Audit-Log")));
  }

  @Test
  @DisplayName("F-80: the list shows login, name, role and status")
  void list() throws Exception {
    jdbc.update("UPDATE app_user SET locked_at = now() WHERE id = ?", clerkId);
    em.clear();
    mvc.perform(get("/admin/users").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("page-clerk")))
        .andExpect(content().string(containsString("Paula Page")))
        .andExpect(content().string(containsString("Sachbearbeitung")))
        .andExpect(content().string(containsString("gesperrt")));
  }

  @Test
  @DisplayName("F-80: admin creates an account; a short password is rejected with a German message")
  void create() throws Exception {
    mvc.perform(get("/admin/users/new").with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Neues Benutzerkonto")));
    mvc.perform(
            post("/admin/users")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("login", "neu-user")
                .param("name", "Neu User")
                .param("role", "MANAGEMENT")
                .param("password", "zu-kurz"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("mindestens 12 Zeichen")))
        .andExpect(content().string(not(containsString("zu-kurz"))));
    mvc.perform(
            post("/admin/users")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("login", "neu-user")
                .param("name", "Neu User")
                .param("role", "MANAGEMENT")
                .param("password", PASSWORD))
        .andExpect(redirectedUrlPattern("/admin/users/*"))
        .andExpect(flash().attribute("success", containsString("neu-user")));
    assertThat(users.findByLogin("neu-user").orElseThrow().getRole()).isEqualTo(Role.MANAGEMENT);
  }

  @Test
  @DisplayName("F-80: admin changes role, unlocks, deactivates and reactivates an account")
  void accountActions() throws Exception {
    mvc.perform(get("/admin/users/" + clerkId).with(user("a").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Deaktivieren")))
        .andExpect(content().string(not(containsString("Entsperren"))));
    mvc.perform(
            post("/admin/users/" + clerkId)
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Paula Neu")
                .param("role", "MANAGEMENT")
                .param("version", String.valueOf(version(clerkId))))
        .andExpect(redirectedUrl("/admin/users/" + clerkId));

    jdbc.update(
        "UPDATE app_user SET failed_login_attempts = 5, locked_at = now() WHERE id = ?", clerkId);
    em.clear();
    mvc.perform(get("/admin/users/" + clerkId).with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Entsperren")));
    mvc.perform(
            post("/admin/users/" + clerkId + "/unlock")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("version", String.valueOf(version(clerkId))))
        .andExpect(redirectedUrl("/admin/users/" + clerkId))
        .andExpect(flash().attribute("success", "Konto entsperrt."));

    mvc.perform(
            post("/admin/users/" + clerkId + "/deactivate")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("version", String.valueOf(version(clerkId))))
        .andExpect(flash().attribute("success", containsString("deaktiviert")));
    em.flush();
    assertThat(
            jdbc.queryForObject(
                "SELECT deactivated_on IS NOT NULL FROM app_user WHERE id = ?",
                Boolean.class,
                clerkId))
        .isTrue();
    mvc.perform(get("/admin/users/" + clerkId).with(user("a").roles("ADMIN")))
        .andExpect(content().string(containsString("Wieder aktivieren")))
        .andExpect(content().string(containsString("12 Monate")));

    mvc.perform(
            post("/admin/users/" + clerkId + "/reactivate")
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("version", String.valueOf(version(clerkId))))
        .andExpect(flash().attribute("success", "Konto wieder aktiviert."));
    em.flush();
    AppUser after = users.findById(clerkId).orElseThrow();
    em.refresh(after);
    assertThat(after.getRole()).isEqualTo(Role.MANAGEMENT);
    assertThat(after.isActive()).isTrue();
    assertThat(after.getDeactivatedOn()).isNull();
    assertThat(after.isLocked()).isFalse();
  }

  @Test
  @DisplayName("F-80: for the last usable administrator, Deaktivieren and other roles are hidden")
  void lastAdministratorHidesActions() throws Exception {
    jdbc.update("UPDATE app_user SET active = FALSE WHERE role = 'ADMIN'");
    long adminId =
        users
            .saveAndFlush(
                new AppUser("page-admin", passwordEncoder.encode(PASSWORD), "Ada", Role.ADMIN, "t"))
            .getId();
    mvc.perform(get("/admin/users/" + adminId).with(user("page-admin").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("letzte aktive Administrator")))
        .andExpect(content().string(not(containsString("/deactivate"))))
        .andExpect(content().string(not(containsString("value=\"CLERK\""))));
    mvc.perform(get("/admin/users/" + clerkId).with(user("page-admin").roles("ADMIN")))
        .andExpect(content().string(containsString("/deactivate")))
        .andExpect(content().string(containsString("value=\"CLERK\"")));
  }

  @Test
  @DisplayName("F-85: saving with an outdated version shows the German note")
  void staleVersion() throws Exception {
    long version = version(clerkId);
    mvc.perform(
            post("/admin/users/" + clerkId)
                .with(csrf())
                .with(user("a").roles("ADMIN"))
                .param("name", "Erste")
                .param("role", "CLERK")
                .param("version", String.valueOf(version)))
        .andExpect(redirectedUrl("/admin/users/" + clerkId));
    em.flush(); // the first save reaches the database before the second admin saves
    mvc.perform(
            post("/admin/users/" + clerkId)
                .with(csrf())
                .with(user("b").roles("ADMIN"))
                .param("name", "Zweite")
                .param("role", "CLERK")
                .param("version", String.valueOf(version)))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("zwischenzeitlich")))
        .andExpect(content().string(containsString("neu laden")));
    mvc.perform(
            post("/admin/users/" + clerkId + "/deactivate")
                .with(csrf())
                .with(user("b").roles("ADMIN"))
                .param("version", String.valueOf(version)))
        .andExpect(flash().attribute("error", containsString("zwischenzeitlich")));
  }

  @Test
  @DisplayName("F-80: clerk and management get 403 on the user pages")
  void forbiddenForClerkAndManagement() throws Exception {
    for (String role : new String[] {"CLERK", "MANAGEMENT"}) {
      mvc.perform(get("/admin/users").with(user("u").roles(role)))
          .andExpect(status().isForbidden());
      mvc.perform(
              post("/admin/users")
                  .with(csrf())
                  .with(user("u").roles(role))
                  .param("login", "hacker")
                  .param("name", "H")
                  .param("role", "ADMIN")
                  .param("password", PASSWORD))
          .andExpect(status().isForbidden());
      mvc.perform(
              post("/admin/users/" + clerkId + "/deactivate")
                  .with(csrf())
                  .with(user("u").roles(role))
                  .param("version", "0"))
          .andExpect(status().isForbidden());
    }
    assertThat(users.findByLogin("hacker")).isEmpty();
  }

  @Test
  @DisplayName("F-80: every user changes their own password at /account/password")
  void ownPassword() throws Exception {
    mvc.perform(get("/account/password").with(user("page-clerk").roles("CLERK")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Aktuelles Passwort")));
    mvc.perform(
            post("/account/password")
                .with(csrf())
                .with(user("page-clerk").roles("CLERK"))
                .param("currentPassword", "falsches-passwort")
                .param("newPassword", "neues-passwort-1")
                .param("confirmPassword", "neues-passwort-1"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("aktuelle Passwort ist nicht korrekt")));
    mvc.perform(
            post("/account/password")
                .with(csrf())
                .with(user("page-clerk").roles("CLERK"))
                .param("currentPassword", PASSWORD)
                .param("newPassword", "neues-passwort-1")
                .param("confirmPassword", "anderes-passwort"))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Wiederholung")));
    mvc.perform(
            post("/account/password")
                .with(csrf())
                .with(user("page-clerk").roles("CLERK"))
                .param("currentPassword", PASSWORD)
                .param("newPassword", "neues-passwort-1")
                .param("confirmPassword", "neues-passwort-1"))
        .andExpect(redirectedUrl("/account/password"))
        .andExpect(flash().attribute("success", containsString("geändert")));
    em.flush();
    em.clear();
    assertThat(
            passwordEncoder.matches(
                "neues-passwort-1", users.findById(clerkId).orElseThrow().getPasswordHash()))
        .isTrue();
    mvc.perform(get("/account/password")).andExpect(status().is3xxRedirection());
  }
}
