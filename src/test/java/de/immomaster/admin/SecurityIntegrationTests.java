package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.security.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** B-6 / F-80: login, CSRF, role-based access and account lockout against a real database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@TestPropertySource(
    properties = {
      "immomaster.admin.initial-user.login=initial-admin",
      "immomaster.admin.initial-user.password=initial-admin-pw-123"
    })
class SecurityIntegrationTests {

  private static final String PASSWORD = "correct-horse-battery";

  @Autowired MockMvc mvc;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  @BeforeEach
  void setUp() {
    users.findByLogin("clerk").ifPresent(users::delete);
    users.save(
        new AppUser(
            "clerk", passwordEncoder.encode(PASSWORD), "Sachbearbeiter", Role.CLERK, "test"));
  }

  @Test
  @DisplayName("F-80: initial administrator is created from configuration with a BCrypt hash")
  void createsInitialAdmin() {
    AppUser admin = users.findByLogin("initial-admin").orElseThrow();
    assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
    assertThat(admin.getPasswordHash()).startsWith("$2");
    assertThat(passwordEncoder.matches("initial-admin-pw-123", admin.getPasswordHash())).isTrue();
  }

  @Test
  @DisplayName("F-80: pages require login; anonymous users are sent to the login page")
  void redirectsAnonymousToLogin() throws Exception {
    mvc.perform(get("/dashboard")).andExpect(status().is3xxRedirection());
    mvc.perform(get("/login"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Anmelden")));
  }

  @Test
  @DisplayName("F-80: login with correct credentials succeeds")
  void logsInWithCorrectPassword() throws Exception {
    mvc.perform(formLogin().user("clerk").password(PASSWORD))
        .andExpect(authenticated().withRoles("CLERK"))
        .andExpect(redirectedUrl("/dashboard"));
  }

  @Test
  @DisplayName("F-80: login with a wrong password fails with a generic message")
  void rejectsWrongPassword() throws Exception {
    mvc.perform(formLogin().user("clerk").password("wrong-password"))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  @DisplayName("F-80: account is locked after 5 failed attempts, even with the right password")
  void locksAfterFiveFailedAttempts() throws Exception {
    for (int i = 0; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS; i++) {
      mvc.perform(formLogin().user("clerk").password("wrong-password"))
          .andExpect(unauthenticated());
    }
    assertThat(users.findByLogin("clerk").orElseThrow().isLocked()).isTrue();

    mvc.perform(formLogin().user("clerk").password(PASSWORD))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?locked"));
  }

  @Test
  @DisplayName("F-80: a successful login resets the failure counter")
  void successResetsFailureCounter() throws Exception {
    mvc.perform(formLogin().user("clerk").password("wrong-password"));
    mvc.perform(formLogin().user("clerk").password(PASSWORD)).andExpect(authenticated());
    assertThat(users.findByLogin("clerk").orElseThrow().getFailedLoginAttempts()).isZero();
  }

  @Test
  @DisplayName("3.3.1: only ADMIN may open the admin area; others get 403")
  void restrictsAdminAreaToAdmins() throws Exception {
    mvc.perform(get("/admin").with(user("a").roles("ADMIN"))).andExpect(status().isOk());
    mvc.perform(get("/admin").with(user("c").roles("CLERK"))).andExpect(status().isForbidden());
    mvc.perform(get("/admin").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName("F-80: POST without CSRF token is rejected")
  void requiresCsrfToken() throws Exception {
    mvc.perform(post("/logout").with(user("c").roles("CLERK"))).andExpect(status().isForbidden());
    mvc.perform(post("/logout").with(user("c").roles("CLERK")).with(csrf()))
        .andExpect(redirectedUrl("/login?logout"));
  }
}
