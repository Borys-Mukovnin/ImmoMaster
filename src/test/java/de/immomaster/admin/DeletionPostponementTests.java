package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.GlobalExceptionHandler;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * F-82, UC-15: the administrator decides per person, confirming only some of the list or postponing
 * someone with a reason. Runs with real commits, because the audit log is written after the commit;
 * the data is removed again after each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DeletionPostponementTests {

  private static final LocalDate START = LocalDate.of(2020, 1, 1);
  private static final LocalDate END = LocalDate.of(2023, 6, 30);
  private static final String REASON = "Laufendes Gerichtsverfahren Az. 12 C 345/26";

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;

  private DeletionTestData data;
  private long property;
  private long first;
  private long second;
  private long firstLease;
  private long secondLease;

  @BeforeEach
  void setUp() {
    cleanUp();
    data = new DeletionTestData(jdbc);
    property = data.property("Zurückstellhaus");
    data.period(property, 2023, "RELEASED", "2024-04-10T09:00:00Z");
    first = data.person("PostFirst");
    second = data.person("PostSecond");
    firstLease = data.lease(property, "V-PST-1", START, END, first);
    secondLease = data.lease(property, "V-PST-2", START, END, second);
  }

  @AfterEach
  void cleanUp() {
    String leases = "(SELECT id FROM lease WHERE lease_number LIKE 'V-PST-%')";
    String properties = "(SELECT id FROM property WHERE name = 'Zurückstellhaus')";
    jdbc.update("DELETE FROM deletion_run");
    jdbc.update("DELETE FROM deletion_postponement");
    jdbc.update(
        "DELETE FROM audit_log WHERE action IN ('DELETION_RUN_EXECUTED', 'DELETION_POSTPONED',"
            + " 'DELETION_POSTPONEMENT_ENDED')");
    jdbc.update("DELETE FROM party_settlement WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM settlement_period WHERE property_id IN " + properties);
    List<Long> persons =
        jdbc.queryForList(
            "DELETE FROM lease_party WHERE lease_id IN " + leases + " RETURNING person_id",
            Long.class);
    jdbc.update("DELETE FROM lease_unit WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM lease WHERE lease_number LIKE 'V-PST-%'");
    persons.forEach(id -> jdbc.update("DELETE FROM person WHERE id = ?", id));
    jdbc.update("DELETE FROM rental_unit WHERE property_id IN " + properties);
    jdbc.update("DELETE FROM property WHERE name = 'Zurückstellhaus'");
  }

  private static LocalDate today() {
    return LocalDate.now(ZoneId.of("Europe/Berlin"));
  }

  private Map<String, ?> send(MockHttpServletRequestBuilder request) throws Exception {
    return mvc.perform(request.with(user("chef").roles("ADMIN")).with(csrf()))
        .andExpect(redirectedUrl("/admin/deletions"))
        .andReturn()
        .getFlashMap();
  }

  private Map<String, ?> detect() throws Exception {
    return send(post("/admin/deletions/detect"));
  }

  private Map<String, Object> openRun() {
    return jdbc.queryForMap(
        "SELECT id, version, detected_at, affected_count, details::text AS details"
            + " FROM deletion_run WHERE status = 'PROPOSED'");
  }

  /** The leases the open run would anonymize. */
  private List<Long> proposedLeases() {
    return jdbc.queryForList(
        "SELECT l::text::bigint FROM deletion_run r,"
            + " jsonb_array_elements(r.details -> 'proposals') p,"
            + " jsonb_array_elements(p -> 'leaseIds') l WHERE r.status = 'PROPOSED'",
        Long.class);
  }

  private long openRuns() {
    return jdbc.queryForObject(
        "SELECT count(*) FROM deletion_run WHERE status = 'PROPOSED'", Long.class);
  }

  private Map<String, ?> confirmSelected(Map<String, Object> run, Long... personIds)
      throws Exception {
    MockHttpServletRequestBuilder request =
        post("/admin/deletions/" + run.get("id") + "/confirm")
            .param("version", run.get("version").toString())
            .param("scope", "selected");
    for (Long id : personIds) {
      request.param("personIds", id.toString());
    }
    return send(request);
  }

  private Map<String, ?> postpone(
      Map<String, Object> run, long personId, String reason, LocalDate followUp) throws Exception {
    return send(
        post("/admin/deletions/" + run.get("id") + "/postpone")
            .param("version", run.get("version").toString())
            .param("personId", Long.toString(personId))
            .param("reason", reason)
            .param("followUp", followUp == null ? "" : followUp.toString()));
  }

  private boolean anonymized(long personId) {
    return jdbc.queryForObject(
            "SELECT anonymized_on FROM person WHERE id = ?", LocalDate.class, personId)
        != null;
  }

  private String page() throws Exception {
    return mvc.perform(get("/admin/deletions").with(user("chef").roles("ADMIN")))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  @Test
  @DisplayName("F-82/UC-15: only the selected persons are anonymized, the others stay proposed")
  void confirmsSelected() throws Exception {
    detect();
    Map<String, Object> run = openRun();

    Map<String, ?> flash = confirmSelected(run, first);

    assertThat(flash.get("success"))
        .isEqualTo(
            "Löschlauf ausgeführt: 1 Person und 1 Vertrag anonymisiert."
                + " Noch auf der Vorschlagsliste: 1 Person.");
    assertThat(anonymized(first)).isTrue();
    assertThat(anonymized(second)).isFalse();
    assertThat(
            jdbc.queryForMap(
                "SELECT status, affected_count FROM deletion_run WHERE id = ?", run.get("id")))
        .containsEntry("status", "EXECUTED")
        .containsEntry("affected_count", 1);
    Map<String, Object> rest = openRun();
    assertThat(rest.get("id")).isNotEqualTo(run.get("id"));
    assertThat(rest.get("detected_at"))
        .as("the rest keeps the detection time")
        .isEqualTo(run.get("detected_at"));
    assertThat(rest.get("affected_count")).isEqualTo(1);
    assertThat(rest.get("details").toString())
        .contains("\"personId\": " + second, "" + secondLease)
        .doesNotContain("\"personId\": " + first);

    String audit = " FROM audit_log WHERE action = 'DELETION_RUN_EXECUTED' AND object_id = ?";
    String runId = run.get("id").toString();
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> jdbc.queryForObject("SELECT count(*)" + audit, Integer.class, runId) == 1);
    assertThat(jdbc.queryForObject("SELECT details::text" + audit, String.class, runId))
        .contains("\"remaining\": \"1\"");

    assertThat(confirmSelected(rest, second).get("success"))
        .isEqualTo("Löschlauf ausgeführt: 1 Person und 1 Vertrag anonymisiert.");
    assertThat(anonymized(second)).isTrue();
    assertThat(openRuns()).isZero();
  }

  @Test
  @DisplayName("F-82/UC-15: confirming without a selection anonymizes nobody")
  void requiresSelection() throws Exception {
    detect();
    Map<String, Object> run = openRun();

    assertThat(confirmSelected(run).get("error"))
        .isEqualTo("Bitte wählen Sie mindestens eine Person aus. Es wurde nichts anonymisiert.");
    assertThat(anonymized(first)).isFalse();
    assertThat(openRun()).containsEntry("version", run.get("version"));
  }

  @Test
  @DisplayName("F-82/UC-15: a person not on the list can't be selected")
  void rejectsUnlistedSelection() throws Exception {
    detect();
    long other = data.person("PostOther");

    assertThat(confirmSelected(openRun(), first, other).get("error"))
        .isEqualTo(
            "Eine ausgewählte Person steht nicht auf der Vorschlagsliste."
                + " Es wurde nichts anonymisiert.");
    assertThat(anonymized(first)).isFalse();
  }

  @Test
  @DisplayName("F-82/UC-15: a postponed person leaves the list until the follow-up date")
  void postponesUntilFollowUp() throws Exception {
    detect();
    LocalDate followUp = today().plusMonths(6);

    Map<String, ?> flash = postpone(openRun(), first, "  " + REASON + "  ", followUp);

    assertThat(flash.get("success").toString()).startsWith("Zurückgestellt bis ");
    assertThat(openRun().get("details").toString()).doesNotContain("\"personId\": " + first);
    assertThat(
            jdbc.queryForMap(
                "SELECT reason, follow_up_date, created_by FROM deletion_postponement"
                    + " WHERE person_id = ?",
                first))
        .containsEntry("reason", REASON)
        .containsEntry("follow_up_date", java.sql.Date.valueOf(followUp))
        .containsEntry("created_by", "chef");
    assertThat(page())
        .contains("Zurückgestellt", REASON, "PostFirst")
        .contains(followUp.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")));

    assertThat(detect().get("success"))
        .as("the next check doesn't propose the person")
        .isEqualTo("Geprüft: 1 Person ist fällig.");
    assertThat(openRun().get("details").toString()).doesNotContain("\"personId\": " + first);

    jdbc.update(
        "UPDATE deletion_postponement SET follow_up_date = ? WHERE person_id = ?", today(), first);
    assertThat(detect().get("success"))
        .as("from the follow-up date on, the person is proposed again")
        .isEqualTo("Geprüft: 2 Personen sind fällig.");
    assertThat(page()).as("the postponement is over").doesNotContain(REASON);
  }

  @Test
  @DisplayName("F-82/3.7: the audit log records the postponement without the reason")
  void auditsWithoutReason() throws Exception {
    detect();
    LocalDate followUp = today().plusMonths(3);
    postpone(openRun(), first, REASON, followUp);

    String entry =
        " FROM audit_log WHERE action = 'DELETION_POSTPONED' AND object_type = 'Person'"
            + " AND object_id = ?";
    String id = Long.toString(first);
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> jdbc.queryForObject("SELECT count(*)" + entry, Integer.class, id) == 1);
    assertThat(jdbc.queryForObject("SELECT details::text" + entry, String.class, id))
        .isEqualTo("{\"followUpDate\": \"" + followUp + "\"}");
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM audit_log WHERE details::text LIKE '%Gerichtsverfahren%'",
                Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("F-82/UC-15: postponing the last person closes the list")
  void postponingLastClosesRun() throws Exception {
    detect();
    postpone(openRun(), first, REASON, today().plusDays(1));
    Map<String, Object> run = openRun();

    postpone(run, second, REASON, today().plusDays(1));

    assertThat(openRuns()).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM deletion_run WHERE id = ?", String.class, run.get("id")))
        .isEqualTo("CANCELLED");
    assertThat(page()).contains("Es gibt keine offene Vorschlagsliste", "PostSecond");
  }

  @Test
  @DisplayName("UC-15: a postponement needs a reason and a follow-up date in the future")
  void validatesPostponement() throws Exception {
    detect();
    Map<String, Object> run = openRun();

    assertThat(postpone(run, first, "   ", today().plusDays(1)).get("error"))
        .isEqualTo("Bitte geben Sie eine Begründung für die Zurückstellung an.");
    assertThat(postpone(run, first, REASON, today()).get("error"))
        .isEqualTo("Das Wiedervorlagedatum muss in der Zukunft liegen.");
    assertThat(postpone(run, first, REASON, null).get("error"))
        .isEqualTo("Das Wiedervorlagedatum muss in der Zukunft liegen.");
    assertThat(postpone(run, first, "x".repeat(501), today().plusDays(1)).get("error"))
        .isEqualTo("Die Begründung darf höchstens 500 Zeichen lang sein.");
    assertThat(postpone(run, data.person("PostOther"), REASON, today().plusDays(1)).get("error"))
        .isEqualTo("Diese Person steht nicht auf der Vorschlagsliste.");

    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
    assertThat(openRun()).containsEntry("version", run.get("version"));
  }

  @Test
  @DisplayName("F-85: a postponement on an outdated list is refused")
  void refusesStaleRun() throws Exception {
    detect();
    Map<String, Object> run = openRun();
    detect();

    assertThat(postpone(run, first, REASON, today().plusDays(1)).get("error"))
        .isEqualTo(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
  }

  @Test
  @DisplayName("UC-15: ending a postponement early lets the next check propose the person")
  void endsPostponement() throws Exception {
    detect();
    postpone(openRun(), first, REASON, today().plusYears(1));
    Map<String, Object> postponement =
        jdbc.queryForMap("SELECT id, version FROM deletion_postponement");

    assertThat(
            send(post("/admin/deletions/postponements/" + postponement.get("id") + "/end")
                    .param("version", "99"))
                .get("error"))
        .isEqualTo(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);

    Map<String, ?> flash =
        send(
            post("/admin/deletions/postponements/" + postponement.get("id") + "/end")
                .param("version", postponement.get("version").toString()));

    assertThat(flash.get("success").toString()).startsWith("Zurückstellung beendet.");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
    assertThat(detect().get("success")).isEqualTo("Geprüft: 2 Personen sind fällig.");
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() ->
            jdbc.queryForObject(
                    "SELECT count(*) FROM audit_log WHERE action = 'DELETION_POSTPONEMENT_ENDED'"
                        + " AND object_id = ?",
                    Integer.class,
                    Long.toString(first))
                == 1);
  }

  @Test
  @DisplayName("F-82: a lease shared with a postponed person stays, the other party is anonymized")
  void sharedLeaseWaitsForPostponed() throws Exception {
    long partner = data.person("PostPartner");
    long shared = data.lease(property, "V-PST-3", START, END, partner, first);
    detect();
    assertThat(proposedLeases()).contains(shared);

    postpone(openRun(), first, REASON, today().plusMonths(1));

    assertThat(proposedLeases())
        .as("the list no longer says the shared lease is anonymized")
        .doesNotContain(shared);
    assertThat(confirmSelected(openRun(), partner).get("success"))
        .isEqualTo(
            "Löschlauf ausgeführt: 1 Person und 0 Verträge anonymisiert."
                + " Noch auf der Vorschlagsliste: 1 Person.");
    assertThat(anonymized(partner)).isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, shared))
        .isNull();
    assertThat(anonymized(first)).isFalse();
  }

  @Test
  @DisplayName("F-82/3.7: anonymizing a person deletes their expired postponement with the reason")
  void anonymizingDeletesReason() throws Exception {
    detect();
    // Ran out after the detection, so the detection hasn't deleted it yet.
    jdbc.update(
        "INSERT INTO deletion_postponement (person_id, reason, follow_up_date) VALUES (?, ?, ?)",
        first,
        REASON,
        today());

    confirmSelected(openRun(), first);

    assertThat(anonymized(first)).isTrue();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
  }

  @Test
  @DisplayName("F-82/3.7: the detection deletes run-out postponements of persons no longer due")
  void detectionDeletesRunOut() throws Exception {
    detect();
    postpone(openRun(), first, REASON, today().plusDays(1));
    jdbc.update("UPDATE lease SET end_date = NULL WHERE id = ?", firstLease);
    jdbc.update("UPDATE deletion_postponement SET follow_up_date = ?", today());

    assertThat(detect().get("success")).isEqualTo("Geprüft: 1 Person ist fällig.");

    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
  }

  @Test
  @DisplayName("F-82/UC-15: a lease shared with a co-tenant who is not selected stays")
  void sharedLeaseWaitsForUnselected() throws Exception {
    long partner = data.person("PostPartner");
    long shared = data.lease(property, "V-PST-3", START, END, partner, first);
    detect();

    assertThat(confirmSelected(openRun(), partner).get("success"))
        .isEqualTo(
            "Löschlauf ausgeführt: 1 Person und 0 Verträge anonymisiert."
                + " Noch auf der Vorschlagsliste: 2 Personen.");
    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, shared))
        .isNull();
    assertThat(openRun().get("details").toString()).contains("\"personId\": " + first);
    assertThat(proposedLeases()).contains(shared);

    confirmSelected(openRun(), first);
    assertThat(
            jdbc.queryForObject(
                "SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, shared))
        .as("with the last party the shared lease goes too")
        .isNotNull();
  }

  @Test
  @DisplayName("F-85: confirming a selection on an outdated list is refused")
  void refusesStaleSelection() throws Exception {
    detect();
    Map<String, Object> run = openRun();
    detect();

    assertThat(confirmSelected(run, first).get("error"))
        .isEqualTo(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    assertThat(anonymized(first)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"CLERK", "MANAGEMENT"})
  @DisplayName("F-82/F-80: only ADMIN may postpone or end a postponement")
  void restrictsToAdmins(String role) throws Exception {
    for (String action : List.of("1/postpone", "postponements/1/end")) {
      mvc.perform(
              post("/admin/deletions/" + action)
                  .param("version", "0")
                  .param("personId", "1")
                  .param("reason", REASON)
                  .param("followUp", today().plusDays(1).toString())
                  .with(user("x").roles(role))
                  .with(csrf()))
          .andExpect(status().isForbidden());
    }
    assertThat(jdbc.queryForObject("SELECT count(*) FROM deletion_postponement", Long.class))
        .isZero();
  }
}
