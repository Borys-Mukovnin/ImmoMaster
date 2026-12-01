package de.immomaster.admin.internal.audit;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read access to the audit log for the admin page (F-81). */
@Service
public class AuditLogQuery {

  /** Entries per page. */
  public static final int PAGE_SIZE = 50;

  /** Time zone of the office: filter dates are local dates there, times are shown in it. */
  public static final ZoneId ZONE = ZoneId.of("Europe/Berlin");

  private final JdbcTemplate jdbc;

  AuditLogQuery(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Returns one page of audit log entries, newest first.
   *
   * @param filter period (both days inclusive), user and action; null fields do not filter
   * @param page zero-based page number; clamped to the existing pages
   * @return the entries of the page and the total number of matching entries
   */
  @Transactional(readOnly = true)
  public AuditLogPage find(AuditLogFilter filter, int page) {
    List<Object> args = new ArrayList<>();
    String where = where(filter, args);
    long total =
        jdbc.queryForObject("SELECT count(*) FROM audit_log a" + where, Long.class, args.toArray());
    int lastPage = (int) Math.max(0, (total - 1) / PAGE_SIZE);
    int safePage = Math.min(Math.max(page, 0), lastPage);
    args.add(PAGE_SIZE);
    args.add((long) safePage * PAGE_SIZE);
    List<AuditLogRow> rows =
        jdbc.query(
            "SELECT a.id, a.occurred_at, u.login, a.action, a.object_type, a.object_id,"
                + " a.details::text AS details"
                + " FROM audit_log a LEFT JOIN app_user u ON u.id = a.app_user_id"
                + where
                + " ORDER BY a.occurred_at DESC, a.id DESC LIMIT ? OFFSET ?",
            (rs, i) ->
                new AuditLogRow(
                    rs.getLong("id"),
                    rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                    rs.getString("login"),
                    rs.getString("action"),
                    rs.getString("object_type"),
                    rs.getString("object_id"),
                    rs.getString("details")),
            args.toArray());
    return new AuditLogPage(rows, safePage, total);
  }

  /**
   * Lists the user accounts for the user filter, ordered by login.
   *
   * @return ID and login of every account
   */
  @Transactional(readOnly = true)
  public List<UserOption> users() {
    return jdbc.query(
        "SELECT id, login FROM app_user ORDER BY login",
        (rs, i) -> new UserOption(rs.getLong("id"), rs.getString("login")));
  }

  /**
   * Lists the actions that occur in the audit log, for the action filter.
   *
   * @return distinct actions, sorted
   */
  @Transactional(readOnly = true)
  public List<String> actions() {
    return jdbc.queryForList("SELECT DISTINCT action FROM audit_log ORDER BY action", String.class);
  }

  private static String where(AuditLogFilter filter, List<Object> args) {
    List<String> conditions = new ArrayList<>();
    if (filter.from() != null) {
      conditions.add("a.occurred_at >= ?");
      args.add(startOf(filter.from()));
    }
    if (filter.to() != null) {
      conditions.add("a.occurred_at < ?");
      args.add(startOf(filter.to().plusDays(1)));
    }
    if (filter.userId() != null) {
      conditions.add("a.app_user_id = ?");
      args.add(filter.userId());
    }
    if (filter.action() != null && !filter.action().isBlank()) {
      conditions.add("a.action = ?");
      args.add(filter.action());
    }
    return conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
  }

  private static OffsetDateTime startOf(LocalDate day) {
    return day.atStartOfDay(ZONE).toOffsetDateTime();
  }

  /**
   * Filter of the audit log page.
   *
   * @param from first day (inclusive) or null
   * @param to last day (inclusive) or null
   * @param userId account ID or null
   * @param action exact action or null/blank
   */
  public record AuditLogFilter(LocalDate from, LocalDate to, Long userId, String action) {}

  /**
   * One audit log entry for display.
   *
   * @param login login of the acting user; null for system actions and deleted accounts
   */
  public record AuditLogRow(
      long id,
      Instant occurredAt,
      String login,
      String action,
      String objectType,
      String objectId,
      String details) {}

  /**
   * One page of entries.
   *
   * @param rows entries of this page
   * @param page zero-based page number
   * @param total number of matching entries on all pages
   */
  public record AuditLogPage(List<AuditLogRow> rows, int page, long total) {

    /** Number of pages, at least 1. */
    public int pageCount() {
      return (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
    }
  }

  /** Entry of the user filter. */
  public record UserOption(long id, String login) {}
}
