package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.security.Role;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** F-81: audit log entries from {@link AuditEvent}s and from logins/logouts. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class AuditLogIntegrationTests {

  private static final String PASSWORD = "correct-horse-battery";

  @Autowired MockMvc mvc;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate transactions;

  private String login;
  private long userId;

  @BeforeEach
  void setUp() {
    login = "audit-" + UUID.randomUUID().toString().substring(0, 8);
    userId =
        users
            .save(
                new AppUser(login, passwordEncoder.encode(PASSWORD), "Prüfer", Role.CLERK, "test"))
            .getId();
  }

  @Test
  @DisplayName("F-81: published AuditEvent is stored after commit with user, time and details")
  void storesPublishedEventAfterCommit() {
    Instant occurredAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    String objectId = UUID.randomUUID().toString();

    transactions.executeWithoutResult(status ->
        events.publishEvent(
            new AuditEvent(
                "SETTLEMENT_RELEASED",
                "Settlement",
                objectId,
                login,
                occurredAt,
                Map.of("year", "2025"))));

    Map<String, Object> row = awaitRow("object_id = ?", objectId);
    assertThat(row.get("app_user_id")).isEqualTo(userId);
    assertThat(row.get("action")).isEqualTo("SETTLEMENT_RELEASED");
    assertThat(row.get("object_type")).isEqualTo("Settlement");
    assertThat(((java.sql.Timestamp) row.get("occurred_at")).toInstant()).isEqualTo(occurredAt);
    assertThat(
            jdbc.queryForObject(
                "SELECT details->>'year' FROM audit_log WHERE object_id = ?",
                String.class,
                objectId))
        .isEqualTo("2025");
  }

  @Test
  @DisplayName("F-81: AuditEvent of a rolled-back transaction is not stored")
  void ignoresEventOfRolledBackTransaction() {
    String rolledBack = UUID.randomUUID().toString();
    String committed = UUID.randomUUID().toString();

    transactions.executeWithoutResult(status -> {
      events.publishEvent(AuditEvent.of("EXPORT_CREATED", "Report", rolledBack, login));
      status.setRollbackOnly();
    });
    transactions.executeWithoutResult(
        status -> events.publishEvent(AuditEvent.of("EXPORT_CREATED", "Report", committed, login)));

    awaitRow("object_id = ?", committed);
    assertThat(count("object_id = ?", rolledBack)).isZero();
  }

  @Test
  @DisplayName("F-81: system action without actor is stored without user")
  void storesSystemActionWithoutUser() {
    String objectId = UUID.randomUUID().toString();

    transactions.executeWithoutResult(status ->
        events.publishEvent(AuditEvent.of("DELETION_RUN_EXECUTED", "DeletionRun", objectId, null)));

    assertThat(awaitRow("object_id = ?", objectId).get("app_user_id")).isNull();
  }

  @Test
  @DisplayName("F-81: successful login and logout are logged for the user")
  void logsLoginAndLogout() throws Exception {
    MockHttpSession session =
        (MockHttpSession)
            mvc.perform(formLogin().user(login).password(PASSWORD))
                .andExpect(authenticated())
                .andReturn()
                .getRequest()
                .getSession();
    mvc.perform(post("/logout").with(csrf()).session(session));

    assertThat(actionsOf(userId)).containsExactly("LOGIN_SUCCESS", "LOGOUT");
  }

  @Test
  @DisplayName("F-81: failed login of a known user is logged with that user and the reason")
  void logsFailedLoginOfKnownUser() throws Exception {
    mvc.perform(formLogin().user(login).password("wrong-password"));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT action, details::text AS details FROM audit_log WHERE app_user_id = ?", userId);
    assertThat(row.get("action")).isEqualTo("LOGIN_FAILURE");
    assertThat((String) row.get("details")).contains("BAD_CREDENTIALS");
  }

  @Test
  @DisplayName("F-81: failed login of an unknown login is logged without user and without the text")
  void logsFailedLoginOfUnknownUserWithoutStoringIt() throws Exception {
    String typo = "geheim-" + UUID.randomUUID();
    long before = count("action = 'LOGIN_FAILURE' AND app_user_id IS NULL");

    mvc.perform(formLogin().user(typo).password(PASSWORD));

    assertThat(count("action = 'LOGIN_FAILURE' AND app_user_id IS NULL")).isEqualTo(before + 1);
    assertThat(
            count(
                "coalesce(object_id, '') || coalesce(object_type, '') || coalesce(details::text, '')"
                    + " LIKE ?",
                "%" + typo + "%"))
        .isZero();
  }

  @Test
  @DisplayName("F-81: the 5th failed login is logged once as ACCOUNT_LOCKED, later ones as LOCKED")
  void logsAccountLockedOnce() throws Exception {
    for (int i = 0; i < AppUser.MAX_FAILED_LOGIN_ATTEMPTS + 1; i++) {
      mvc.perform(formLogin().user(login).password("wrong-password"));
    }

    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> actionsOf(userId).contains("ACCOUNT_LOCKED"));
    List<String> actions = actionsOf(userId);
    assertThat(actions).containsOnlyOnce("ACCOUNT_LOCKED");
    assertThat(actions.stream().filter("LOGIN_FAILURE"::equals)).hasSize(6);
    assertThat(
            jdbc.queryForObject(
                "SELECT details->>'reason' FROM audit_log WHERE app_user_id = ?"
                    + " AND action = 'LOGIN_FAILURE' ORDER BY id DESC LIMIT 1",
                String.class,
                userId))
        .isEqualTo("LOCKED");
  }

  @Test
  @DisplayName("F-81: deleting a user keeps the audit entries and only removes the link")
  void keepsEntriesWhenUserIsDeleted() throws Exception {
    mvc.perform(formLogin().user(login).password(PASSWORD)).andExpect(authenticated());
    long entryId =
        jdbc.queryForObject(
            "SELECT id FROM audit_log WHERE app_user_id = ? AND action = 'LOGIN_SUCCESS'",
            Long.class,
            userId);

    jdbc.update("DELETE FROM app_user WHERE id = ?", userId);

    assertThat(
            jdbc.queryForObject(
                "SELECT app_user_id FROM audit_log WHERE id = ?", Long.class, entryId))
        .isNull();
  }

  private Map<String, Object> awaitRow(String condition, Object arg) {
    await().atMost(Duration.ofSeconds(10)).until(() -> count(condition, arg) == 1);
    return jdbc.queryForMap(
        "SELECT app_user_id, occurred_at, action, object_type, details::text AS details"
            + " FROM audit_log WHERE "
            + condition,
        arg);
  }

  private long count(String condition, Object... args) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_log WHERE " + condition, Long.class, args);
  }

  private List<String> actionsOf(long appUserId) {
    return jdbc.queryForList(
        "SELECT action FROM audit_log WHERE app_user_id = ? ORDER BY id", String.class, appUserId);
  }
}
