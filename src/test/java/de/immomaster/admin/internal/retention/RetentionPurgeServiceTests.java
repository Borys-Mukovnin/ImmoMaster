package de.immomaster.admin.internal.retention;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.retention.RetentionPurgeService.PurgeResult;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-82, spec 3.7: audit log entries are deleted after 12 months, deactivated user accounts 12
 * months after deactivation (seeded parameters). "Today" is fixed to 01.12.2026 03:00 Berlin, so
 * the cutoffs are 01.12.2025 03:00 (audit log) and 01.12.2025 (users). Each test is rolled back.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class RetentionPurgeServiceTests {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final ZonedDateTime NOW = ZonedDateTime.of(2026, 12, 1, 3, 0, 0, 0, BERLIN);

  @Autowired JdbcTemplate jdbc;
  @Autowired ScheduledTaskHolder scheduledTasks;

  private RetentionPurgeService service;

  @BeforeEach
  void setUp() {
    service = new RetentionPurgeService(jdbc, Clock.fixed(NOW.toInstant(), BERLIN));
    // Start from an empty audit log so counts only reflect this test's rows.
    jdbc.update("DELETE FROM audit_log");
  }

  @Test
  @DisplayName("F-82: audit log entry older than 12 months is deleted, a younger one is kept")
  void deletesAuditLogEntriesOlderThanRetention() {
    long expired = insertAuditEntry(NOW.minusMonths(12).minusDays(1), null);
    long kept = insertAuditEntry(NOW.minusMonths(12).plusDays(1), null);

    PurgeResult result = service.purge().orElseThrow();

    assertThat(result.auditLogEntriesDeleted()).isEqualTo(1);
    assertThat(auditEntryExists(expired)).isFalse();
    assertThat(auditEntryExists(kept)).isTrue();
  }

  @Test
  @DisplayName("F-82: audit log entry exactly at the 12-month cutoff is kept")
  void keepsAuditLogEntryAtCutoff() {
    long atCutoff = insertAuditEntry(NOW.minusMonths(12), null);

    service.purge().orElseThrow();

    assertThat(auditEntryExists(atCutoff)).isTrue();
  }

  @Test
  @DisplayName("F-82: purge is scheduled monthly on the 1st at 03:00")
  void isScheduledMonthly() {
    assertThat(scheduledTasks.getScheduledTasks())
        .map(ScheduledTask::getTask)
        .filteredOn(CronTask.class::isInstance)
        .map(task -> ((CronTask) task).getExpression())
        .contains("0 0 3 1 * *");
  }

  @Test
  @DisplayName("F-82: user deactivated more than 12 months ago is deleted, a later one is kept")
  void deletesUsersDeactivatedLongerThanRetention() {
    long expired = insertUser("left2024", false, LocalDate.of(2025, 11, 30));
    long onCutoff = insertUser("leftcutoff", false, LocalDate.of(2025, 12, 1));
    long recent = insertUser("left2025", false, LocalDate.of(2025, 12, 2));

    PurgeResult result = service.purge().orElseThrow();

    assertThat(result.userAccountsDeleted()).isEqualTo(1);
    assertThat(userExists(expired)).isFalse();
    assertThat(userExists(onCutoff)).isTrue();
    assertThat(userExists(recent)).isTrue();
  }

  @Test
  @DisplayName("F-82: active users are never deleted, even with an old deactivation date")
  void neverDeletesActiveUsers() {
    long activeAdmin = insertUser("lastadmin", "ADMIN", true, null);
    long reactivated = insertUser("reactivated", "CLERK", true, LocalDate.of(2020, 1, 1));

    service.purge().orElseThrow();

    assertThat(userExists(activeAdmin)).isTrue();
    assertThat(userExists(reactivated)).isTrue();
  }

  @Test
  @DisplayName("F-82: remaining audit entries of a deleted user lose the link, not the entry")
  void unlinksRemainingAuditEntriesOfDeletedUser() {
    long user = insertUser("left2024", false, LocalDate.of(2025, 6, 30));
    long entry = insertAuditEntry(NOW.minusMonths(6), user);

    service.purge().orElseThrow();

    assertThat(userExists(user)).isFalse();
    assertThat(auditEntryExists(entry)).isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT app_user_id FROM audit_log WHERE id = ?", Long.class, entry))
        .isNull();
  }

  @Test
  @DisplayName("F-82: invalid retention parameter skips the whole run, nothing is deleted")
  void skipsRunWithInvalidParameter() {
    long expiredEntry = insertAuditEntry(NOW.minusYears(3), null);
    long expiredUser = insertUser("left2020", false, LocalDate.of(2020, 1, 1));
    jdbc.update(
        "UPDATE system_parameter SET param_value = 'zwölf' WHERE param_key = ?",
        RetentionPurgeService.USER_MONTHS);

    assertThat(service.purge()).isEmpty();

    assertThat(auditEntryExists(expiredEntry)).isTrue();
    assertThat(userExists(expiredUser)).isTrue();
  }

  @Test
  @DisplayName("F-82: missing retention parameter skips the whole run, nothing is deleted")
  void skipsRunWithMissingParameter() {
    long expiredEntry = insertAuditEntry(NOW.minusYears(3), null);
    jdbc.update(
        "DELETE FROM system_parameter WHERE param_key = ?", RetentionPurgeService.AUDIT_LOG_MONTHS);

    assertThat(service.purge()).isEmpty();
    assertThat(auditEntryExists(expiredEntry)).isTrue();
  }

  @Test
  @DisplayName("F-82: zero months is rejected as retention period")
  void skipsRunWithZeroMonths() {
    long entry = insertAuditEntry(NOW.minusDays(1), null);
    jdbc.update(
        "UPDATE system_parameter SET param_value = '0' WHERE param_key = ?",
        RetentionPurgeService.AUDIT_LOG_MONTHS);

    assertThat(service.purge()).isEmpty();
    assertThat(auditEntryExists(entry)).isTrue();
  }

  @Test
  @DisplayName("F-82: the run is logged with counts only, without logins (3.7)")
  void logsRunWithoutPersonalData() {
    insertAuditEntry(NOW.minusMonths(13), null);
    insertUser("erika.mustermann", false, LocalDate.of(2024, 1, 1));

    service.purge().orElseThrow();

    var row =
        jdbc.queryForMap(
            "SELECT app_user_id, occurred_at, object_type, details::text AS details"
                + " FROM audit_log WHERE action = ?",
            RetentionPurgeService.ACTION);
    assertThat(row.get("app_user_id")).isNull();
    assertThat(((Timestamp) row.get("occurred_at")).toInstant()).isEqualTo(NOW.toInstant());
    assertThat(row.get("object_type")).isEqualTo("retention");
    assertThat((String) row.get("details"))
        .contains("\"auditLogEntriesDeleted\": 1")
        .contains("\"userAccountsDeleted\": 1")
        .doesNotContain("erika");
  }

  private long insertAuditEntry(ZonedDateTime occurredAt, Long userId) {
    return jdbc.queryForObject(
        "INSERT INTO audit_log (app_user_id, occurred_at, action) VALUES (?, ?, 'LOGIN_SUCCESS')"
            + " RETURNING id",
        Long.class,
        userId,
        Timestamp.from(occurredAt.toInstant()));
  }

  private long insertUser(String login, boolean active, LocalDate deactivatedOn) {
    return insertUser(login, "CLERK", active, deactivatedOn);
  }

  private long insertUser(String login, String role, boolean active, LocalDate deactivatedOn) {
    return jdbc.queryForObject(
        "INSERT INTO app_user (login, password_hash, role, active, deactivated_on)"
            + " VALUES (?, 'x', ?, ?, ?) RETURNING id",
        Long.class,
        login,
        role,
        active,
        deactivatedOn);
  }

  private boolean auditEntryExists(long id) {
    return jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE id = ?", Integer.class, id)
        == 1;
  }

  private boolean userExists(long id) {
    return jdbc.queryForObject("SELECT count(*) FROM app_user WHERE id = ?", Integer.class, id)
        == 1;
  }
}
