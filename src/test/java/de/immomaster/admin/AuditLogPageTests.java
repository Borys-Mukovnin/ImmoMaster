package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.audit.AuditLogQuery;
import de.immomaster.admin.internal.audit.AuditLogQuery.AuditLogFilter;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/** F-81, E-13: audit log page for administrators. Each test is rolled back. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class AuditLogPageTests {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired AuditLogQuery query;

  private long clerkId;

  @BeforeEach
  void setUp() {
    jdbc.update("DELETE FROM audit_log");
    clerkId =
        jdbc.queryForObject(
            "INSERT INTO app_user (login, password_hash, role) VALUES ('page-clerk', 'x', 'CLERK')"
                + " RETURNING id",
            Long.class);
  }

  @Test
  @DisplayName("F-81, E-13: only ADMIN may open the audit log; CLERK and MANAGEMENT get 403")
  void restrictsToAdmins() throws Exception {
    mvc.perform(get("/admin/audit").with(user("a").roles("ADMIN"))).andExpect(status().isOk());
    mvc.perform(get("/admin/audit").with(user("c").roles("CLERK")))
        .andExpect(status().isForbidden());
    mvc.perform(get("/admin/audit").with(user("m").roles("MANAGEMENT")))
        .andExpect(status().isForbidden());
  }

  @Test
  @DisplayName(
      "F-81: entries show time, user (or System), action, object and details, newest first")
  void showsEntriesNewestFirst() throws Exception {
    insert(LocalDateTime.of(2026, 11, 2, 9, 15), clerkId, "LOGIN_SUCCESS", null, null, null);
    insert(
        LocalDateTime.of(2026, 11, 3, 10, 0),
        null,
        "RETENTION_PURGE",
        "retention",
        "7",
        "{\"auditLogEntriesDeleted\": 3}");

    String html = page("");

    assertThat(html)
        .contains("03.11.2026 10:00:00", "System", "Löschung nach Aufbewahrungsfrist")
        .contains("retention 7", "auditLogEntriesDeleted")
        .contains("02.11.2026 09:15:00", "page-clerk", ">Anmeldung</td>");
    assertThat(html.indexOf("Löschung nach Aufbewahrungsfrist</td>"))
        .isLessThan(html.indexOf(">Anmeldung</td>"));
  }

  @Test
  @DisplayName("F-81: period filter includes the whole first and last day (Berlin time)")
  void filtersByPeriodInclusive() {
    insert(LocalDateTime.of(2026, 10, 31, 23, 59), null, "BEFORE", null, null, null);
    insert(LocalDateTime.of(2026, 11, 1, 0, 0), null, "FIRST_DAY", null, null, null);
    insert(LocalDateTime.of(2026, 11, 30, 23, 59), null, "LAST_DAY", null, null, null);
    insert(LocalDateTime.of(2026, 12, 1, 0, 0), null, "AFTER", null, null, null);

    var rows =
        query
            .find(
                new AuditLogFilter(
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), null, null),
                0)
            .rows();

    assertThat(rows)
        .extracting(AuditLogQuery.AuditLogRow::action)
        .containsExactly("LAST_DAY", "FIRST_DAY");
  }

  @Test
  @DisplayName("F-81: user and action filters combine")
  void combinesUserAndActionFilter() throws Exception {
    insert(LocalDateTime.of(2026, 11, 2, 9, 0), clerkId, "LOGIN_SUCCESS", null, null, null);
    insert(LocalDateTime.of(2026, 11, 2, 9, 5), clerkId, "LOGOUT", null, null, null);
    insert(LocalDateTime.of(2026, 11, 2, 9, 10), null, "LOGIN_SUCCESS", null, null, null);

    var rows = query.find(new AuditLogFilter(null, null, clerkId, "LOGIN_SUCCESS"), 0).rows();
    assertThat(rows).singleElement().satisfies(r -> assertThat(r.login()).isEqualTo("page-clerk"));

    String html = page("?user=" + clerkId + "&action=LOGIN_SUCCESS");
    assertThat(rowCount(html)).isEqualTo(1);
  }

  @Test
  @DisplayName("F-81: 50 entries per page, further entries on the next page")
  void pagesBy50() throws Exception {
    jdbc.update(
        "INSERT INTO audit_log (occurred_at, action)"
            + " SELECT now() - (n || ' minutes')::interval, 'LOGIN_SUCCESS' FROM generate_series(1, 51) n");

    assertThat(rowCount(page(""))).isEqualTo(50);
    String second = page("?page=1");
    assertThat(rowCount(second)).isEqualTo(1);
    assertThat(second).contains("Seite 2 von 2 (51 Einträge)");
  }

  @Test
  @DisplayName("F-81: failed login of an unknown account is shown as unknown user, not as System")
  void labelsUnknownLoginFailure() throws Exception {
    insert(LocalDateTime.of(2026, 11, 2, 9, 0), null, "LOGIN_FAILURE", null, null, null);

    assertThat(page("")).contains("Unbekannter Benutzer", "Anmeldung fehlgeschlagen");
  }

  @Test
  @DisplayName("F-81: period, user and action filters combine")
  void combinesAllFilters() {
    insert(LocalDateTime.of(2026, 10, 31, 12, 0), clerkId, "LOGOUT", null, "outside", null);
    insert(LocalDateTime.of(2026, 11, 15, 12, 0), clerkId, "LOGOUT", null, "match", null);
    insert(LocalDateTime.of(2026, 11, 15, 12, 5), clerkId, "LOGIN_SUCCESS", null, "action", null);
    insert(LocalDateTime.of(2026, 11, 15, 12, 10), null, "LOGOUT", null, "user", null);

    var rows =
        query
            .find(
                new AuditLogFilter(
                    LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), clerkId, "LOGOUT"),
                0)
            .rows();

    assertThat(rows).extracting(AuditLogQuery.AuditLogRow::objectId).containsExactly("match");
  }

  @Test
  @DisplayName("F-81: paging links keep all filters")
  void pagingLinksKeepFilters() throws Exception {
    jdbc.update(
        "INSERT INTO audit_log (app_user_id, occurred_at, action)"
            + " SELECT ?, timestamptz '2026-11-15 12:00 Europe/Berlin' - (n || ' minutes')::interval,"
            + " 'LOGOUT' FROM generate_series(1, 60) n",
        clerkId);

    String html = page("?from=2026-11-01&to=2026-11-30&user=" + clerkId + "&action=LOGOUT");

    assertThat(html)
        .contains(
            "/admin/audit?from=2026-11-01&amp;to=2026-11-30&amp;user="
                + clerkId
                + "&amp;action=LOGOUT&amp;page=1");
  }

  @Test
  @DisplayName("F-81: page numbers outside the existing pages show the nearest page")
  void clampsPageNumber() throws Exception {
    jdbc.update(
        "INSERT INTO audit_log (occurred_at, action)"
            + " SELECT now() - (n || ' minutes')::interval, 'LOGOUT' FROM generate_series(1, 51) n");

    String tooHigh = page("?page=99");
    assertThat(rowCount(tooHigh)).isEqualTo(1);
    assertThat(tooHigh).contains("Seite 2 von 2").doesNotContain("Keine Einträge");
    assertThat(rowCount(page("?page=-3"))).isEqualTo(50);
  }

  @Test
  @DisplayName("F-81: free text from other modules is escaped (no script injection)")
  void escapesFreeText() throws Exception {
    insert(
        LocalDateTime.of(2026, 11, 2, 9, 0),
        null,
        "<script>alert(1)</script>",
        "<b>type</b>",
        "<img src=x>",
        "{\"x\": \"<script>alert(2)</script>\"}");

    String html = page("");

    assertThat(html).doesNotContain("<script>", "<b>type</b>", "<img src=x>");
    assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;", "&lt;img src=x&gt;");
  }

  @Test
  @DisplayName("F-81: empty result shows a German hint")
  void showsHintForEmptyResult() throws Exception {
    assertThat(page("?action=NOTHING")).contains("Keine Einträge für die gewählten Filter.");
  }

  @Test
  @DisplayName("F-81: start after end is rejected with a German hint")
  void rejectsInvertedPeriod() throws Exception {
    assertThat(page("?from=2026-11-30&to=2026-11-01"))
        .contains("Das Startdatum darf nicht nach dem Enddatum liegen.");
  }

  @Test
  @DisplayName("NF-20: page loads within 1 s with 12 months of entries")
  void loadsQuicklyWithTwelveMonthsOfEntries() throws Exception {
    // ~20,000 entries: about 55 per day over a year (logins of 10 users plus other actions).
    jdbc.update(
        "INSERT INTO audit_log (app_user_id, occurred_at, action)"
            + " SELECT CASE WHEN n % 3 = 0 THEN ? END, now() - (n * 26 || ' minutes')::interval,"
            + " CASE WHEN n % 2 = 0 THEN 'LOGIN_SUCCESS' ELSE 'LOGOUT' END"
            + " FROM generate_series(1, 20000) n",
        clerkId);
    jdbc.execute("ANALYZE audit_log");
    page(""); // warm-up (template compilation)
    LocalDate today = LocalDate.now(AuditLogQuery.ZONE);

    assertThat(millisFor("")).isLessThan(1000);
    assertThat(
            millisFor(
                "?user="
                    + clerkId
                    + "&action=LOGIN_SUCCESS&from="
                    + today.minusMonths(12)
                    + "&to="
                    + today))
        .isLessThan(1000);
    assertThat(millisFor("?page=300")).isLessThan(1000);
  }

  private String page(String queryString) throws Exception {
    return mvc.perform(get("/admin/audit" + queryString).with(user("admin").roles("ADMIN")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private long millisFor(String queryString) throws Exception {
    long start = System.nanoTime();
    page(queryString);
    return (System.nanoTime() - start) / 1_000_000;
  }

  private static int rowCount(String html) {
    return html.split("class=\"audit-row\"", -1).length - 1;
  }

  private void insert(
      LocalDateTime berlinTime,
      Long userId,
      String action,
      String objectType,
      String objectId,
      String details) {
    jdbc.update(
        "INSERT INTO audit_log (app_user_id, occurred_at, action, object_type, object_id, details)"
            + " VALUES (?, ?, ?, ?, ?, CAST(? AS JSONB))",
        userId,
        Timestamp.from(berlinTime.atZone(BERLIN).toInstant()),
        action,
        objectType,
        objectId,
        details);
  }
}
