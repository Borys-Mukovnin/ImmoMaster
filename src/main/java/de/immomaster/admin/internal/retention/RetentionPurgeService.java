package de.immomaster.admin.internal.retention;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-82, spec 3.7 (Löschkonzept): removes admin-owned data whose retention period has passed: audit
 * log entries after {@code admin.retention.audit-log-months}, deactivated user accounts {@code
 * admin.retention.user-months} after their deactivation. Former tenants are handled by the deletion
 * run, not here.
 */
@Service
public class RetentionPurgeService {

  static final String AUDIT_LOG_MONTHS = "admin.retention.audit-log-months";
  static final String USER_MONTHS = "admin.retention.user-months";
  static final String ACTION = "RETENTION_PURGE";

  private static final Logger log = LoggerFactory.getLogger(RetentionPurgeService.class);

  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Autowired
  RetentionPurgeService(JdbcTemplate jdbc) {
    this(jdbc, Clock.systemDefaultZone());
  }

  RetentionPurgeService(JdbcTemplate jdbc, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /**
   * Deletes expired audit log entries and user accounts in one transaction and records the run in
   * the audit log with counts only (no logins or names, spec 3.7). If a retention parameter is
   * missing or not a positive whole number, nothing is deleted.
   *
   * @return what was deleted, or empty if the run was skipped because of an invalid parameter
   */
  @Transactional
  public Optional<PurgeResult> purge() {
    Optional<Integer> auditLogMonths = months(AUDIT_LOG_MONTHS);
    Optional<Integer> userMonths = months(USER_MONTHS);
    if (auditLogMonths.isEmpty() || userMonths.isEmpty()) {
      return Optional.empty();
    }

    OffsetDateTime auditLogCutoff =
        ZonedDateTime.now(clock).minusMonths(auditLogMonths.get()).toOffsetDateTime();
    int auditLogEntries =
        jdbc.update("DELETE FROM audit_log WHERE occurred_at < ?", auditLogCutoff);

    // Only deactivated accounts are candidates, so an active (e.g. the last) administrator is never
    // touched. Remaining audit entries keep their row but lose the link to the deleted account.
    LocalDate userCutoff = LocalDate.now(clock).minusMonths(userMonths.get());
    List<Long> userIds =
        jdbc.queryForList(
            "SELECT id FROM app_user WHERE active = FALSE AND deactivated_on IS NOT NULL"
                + " AND deactivated_on < ?",
            Long.class,
            userCutoff);
    for (Long userId : userIds) {
      jdbc.update("UPDATE audit_log SET app_user_id = NULL WHERE app_user_id = ?", userId);
      jdbc.update("DELETE FROM app_user WHERE id = ?", userId);
    }

    PurgeResult result = new PurgeResult(auditLogEntries, userIds.size());
    jdbc.update(
        "INSERT INTO audit_log (occurred_at, action, object_type, details)"
            + " VALUES (?, ?, 'retention', CAST(? AS JSONB))",
        OffsetDateTime.now(clock),
        ACTION,
        "{\"auditLogEntriesDeleted\": %d, \"userAccountsDeleted\": %d}"
            .formatted(result.auditLogEntriesDeleted(), result.userAccountsDeleted()));
    log.info(
        "Retention purge: {} audit log entries and {} user accounts deleted",
        result.auditLogEntriesDeleted(),
        result.userAccountsDeleted());
    return Optional.of(result);
  }

  // Read directly from admin's own table until the SystemParameters port (B-5) is available.
  private Optional<Integer> months(String key) {
    List<String> values =
        jdbc.queryForList(
            "SELECT param_value FROM system_parameter WHERE param_key = ?", String.class, key);
    try {
      int months = Integer.parseInt(values.getFirst().trim());
      if (months > 0) {
        return Optional.of(months);
      }
    } catch (RuntimeException e) {
      // missing or not a number: handled below
    }
    log.error(
        "Retention purge skipped: system parameter {} must be a positive number of months, is {}",
        key,
        values.isEmpty() ? "missing" : "'" + values.getFirst() + "'");
    return Optional.empty();
  }

  /** Counts of one purge run. */
  public record PurgeResult(int auditLogEntriesDeleted, int userAccountsDeleted) {}
}
