package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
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
import de.immomaster.admin.internal.user.UserManagementService;
import de.immomaster.common.security.Role;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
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
  @Autowired JdbcTemplate jdbc;
  @Autowired UserManagementService userManagement;

  @Autowired
  @Qualifier("initialAdminCreator")
  ApplicationRunner initialAdminCreator;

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
  @DisplayName("3.5: after login the page header shows the display name of the account")
  void showsDisplayNameInHeader() throws Exception {
    var session =
        mvc.perform(formLogin().user("clerk").password(PASSWORD))
            .andReturn()
            .getRequest()
            .getSession();
    mvc.perform(get("/persons").session((org.springframework.mock.web.MockHttpSession) session))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString(">Sachbearbeiter<")));
  }

  @Test
  @DisplayName("F-80: login with a wrong password fails with a generic message")
  void rejectsWrongPassword() throws Exception {
    mvc.perform(formLogin().user("clerk").password("wrong-password"))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  @DisplayName("F-80: 4 failed attempts keep the account open, the 5th locks it")
  void locksExactlyOnFifthFailedAttempt() throws Exception {
    for (int i = 1; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS; i++) {
      failLogin("clerk");
    }
    AppUser afterFour = users.findByLogin("clerk").orElseThrow();
    assertThat(afterFour.getFailedLoginAttempts()).isEqualTo(4);
    assertThat(afterFour.isLocked()).isFalse();

    failLogin("clerk");
    assertThat(users.findByLogin("clerk").orElseThrow().isLocked()).isTrue();
  }

  @Test
  @DisplayName(
      "F-80: a locked account is rejected even with the right password, with the generic message")
  void lockedAccountRejectsCorrectPassword() throws Exception {
    for (int i = 0; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS; i++) {
      failLogin("clerk");
    }
    mvc.perform(formLogin().user("clerk").password(PASSWORD))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  @DisplayName(
      "F-80, F-81: parallel failed logins are all counted, lock the account and log one lockout")
  void countsConcurrentFailedLogins() throws Exception {
    int attempts = 10;
    ExecutorService pool = Executors.newFixedThreadPool(attempts);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<Integer>> results = new ArrayList<>();
    for (int i = 0; i < attempts; i++) {
      results.add(
          pool.submit(() -> {
            start.await();
            return mvc.perform(formLogin().user("clerk").password("wrong-password"))
                .andReturn()
                .getResponse()
                .getStatus();
          }));
    }
    start.countDown();
    for (Future<Integer> result : results) {
      assertThat(result.get(30, TimeUnit.SECONDS)).isEqualTo(302);
    }
    pool.shutdown();

    AppUser user = users.findByLogin("clerk").orElseThrow();
    assertThat(user.isLocked()).isTrue();
    assertThat(user.getFailedLoginAttempts())
        .isGreaterThanOrEqualTo(AppUser.MAX_FAILED_LOGIN_ATTEMPTS);
    await().atMost(Duration.ofSeconds(10)).until(() -> lockoutEntries(user.getId()) >= 1);
    Thread.sleep(500); // give a (wrong) second lockout entry the chance to appear
    assertThat(lockoutEntries(user.getId())).isEqualTo(1);
  }

  private long lockoutEntries(long appUserId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_log WHERE action = 'ACCOUNT_LOCKED' AND app_user_id = ?",
        Long.class,
        appUserId);
  }

  @Test
  @DisplayName("F-80: unknown and inactive logins fail with the same generic message")
  void unknownAndInactiveLoginsFailGenerically() throws Exception {
    mvc.perform(formLogin().user("nobody").password(PASSWORD))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
    jdbc.update("UPDATE app_user SET active = FALSE WHERE login = 'clerk'");
    mvc.perform(formLogin().user("clerk").password(PASSWORD))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  @DisplayName("F-80: a successful login resets the failure counter")
  void successResetsFailureCounter() throws Exception {
    failLogin("clerk");
    assertThat(users.findByLogin("clerk").orElseThrow().getFailedLoginAttempts()).isEqualTo(1);
    mvc.perform(formLogin().user("clerk").password(PASSWORD)).andExpect(authenticated());
    assertThat(users.findByLogin("clerk").orElseThrow().getFailedLoginAttempts()).isZero();
  }

  @Test
  @DisplayName("F-80: restart with env vars restores a locked-out initial admin")
  void restoresLockedInitialAdmin() throws Exception {
    jdbc.update(
        "UPDATE app_user SET locked_at = now(), failed_login_attempts = 5 WHERE login = 'initial-admin'");
    initialAdminCreator.run(null);
    mvc.perform(formLogin().user("initial-admin").password("initial-admin-pw-123"))
        .andExpect(authenticated().withRoles("ADMIN"));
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

  private void failLogin(String login) throws Exception {
    mvc.perform(formLogin().user(login).password("wrong-password"))
        .andExpect(unauthenticated())
        .andExpect(redirectedUrl("/login?error"));
  }

  @Test
  @DisplayName("3.7: passwords are hashed with BCrypt cost factor 12; older hashes stay valid")
  void bcryptCostFactor12() {
    assertThat(passwordEncoder.encode(PASSWORD)).startsWith("$2a$12$");
    String cost10 = new BCryptPasswordEncoder(10).encode(PASSWORD);
    assertThat(passwordEncoder.matches(PASSWORD, cost10)).isTrue();
  }

  @Test
  @DisplayName("3.5: the page header links to the own password change")
  void headerLinksToPasswordChange() throws Exception {
    mvc.perform(get("/dashboard").session(login("clerk")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("/account/password")));
  }

  @Test
  @DisplayName("F-80: deactivating a user ends their open session at once")
  void deactivationEndsOpenSession() throws Exception {
    MockHttpSession session = login("clerk");
    mvc.perform(get("/dashboard").session(session)).andExpect(status().isOk());

    AppUser clerk = users.findByLogin("clerk").orElseThrow();
    asAdmin(() -> userManagement.deactivate(clerk.getId(), clerk.getVersion()));

    mvc.perform(get("/dashboard").session(session)).andExpect(redirectedUrl("/login?expired"));
  }

  @Test
  @DisplayName("F-80: a role change ends the open session, so the old rights end at once")
  void roleChangeEndsOpenSession() throws Exception {
    MockHttpSession session = login("clerk");
    AppUser clerk = users.findByLogin("clerk").orElseThrow();
    asAdmin(() ->
        userManagement.update(
            clerk.getId(), "Sachbearbeiter", Role.MANAGEMENT, clerk.getVersion()));
    mvc.perform(get("/dashboard").session(session)).andExpect(redirectedUrl("/login?expired"));
    mvc.perform(formLogin().user("clerk").password(PASSWORD))
        .andExpect(authenticated().withRoles("MANAGEMENT"));
  }

  @Test
  @DisplayName("F-80: changing the own password ends the other sessions, the current one stays")
  void ownPasswordChangeEndsOtherSessions() throws Exception {
    MockHttpSession current = login("clerk");
    MockHttpSession other = login("clerk");
    mvc.perform(
            post("/account/password")
                .session(current)
                .with(csrf())
                .param("currentPassword", PASSWORD)
                .param("newPassword", "brand-new-password")
                .param("confirmPassword", "brand-new-password"))
        .andExpect(redirectedUrl("/account/password"));
    mvc.perform(get("/dashboard").session(current)).andExpect(status().isOk());
    mvc.perform(get("/dashboard").session(other)).andExpect(redirectedUrl("/login?expired"));
  }

  @Test
  @DisplayName("F-80: 5 wrong current passwords lock the account and end its session")
  void wrongCurrentPasswordsLockAndEndSession() throws Exception {
    MockHttpSession session = login("clerk");
    for (int i = 0; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS; i++) {
      mvc.perform(
              post("/account/password")
                  .session(session)
                  .with(csrf())
                  .param("currentPassword", "wrong-password-" + i)
                  .param("newPassword", "brand-new-password")
                  .param("confirmPassword", "brand-new-password"))
          .andExpect(status().isOk());
    }
    assertThat(users.findByLogin("clerk").orElseThrow().isLocked()).isTrue();
    mvc.perform(get("/dashboard").session(session)).andExpect(redirectedUrl("/login?expired"));
  }

  private MockHttpSession login(String login) throws Exception {
    return (MockHttpSession)
        mvc.perform(formLogin().user(login).password(PASSWORD))
            .andExpect(authenticated())
            .andReturn()
            .getRequest()
            .getSession();
  }

  private static void asAdmin(Runnable action) {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("test-admin", "x", "ROLE_ADMIN"));
    try {
      action.run();
    } finally {
      SecurityContextHolder.clearContext();
    }
  }
}
