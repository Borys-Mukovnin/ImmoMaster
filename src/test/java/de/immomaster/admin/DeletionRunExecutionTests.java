package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.document.PdfStore;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * F-82, T-24, F-85: confirming and discarding a deletion run. Runs with real commits, because the
 * audit log and the ledger react after the commit; the data is removed again after each test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class DeletionRunExecutionTests {

  private static final LocalDate START = LocalDate.of(2020, 1, 1);
  private static final LocalDate END = LocalDate.of(2023, 6, 30);
  private static final byte[] LETTER = "%PDF-1.7 Mieter11".getBytes(StandardCharsets.US_ASCII);

  @TempDir static Path volume;

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    registry.add("immomaster.document.storage-root", () -> volume.toString());
  }

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired PdfStore pdfs;

  private DeletionTestData data;
  private long property;
  private long mieter11;
  private long lease;

  @BeforeEach
  void setUp() {
    cleanUp();
    data = new DeletionTestData(jdbc);
    property = data.property("Löschlaufhaus");
    data.period(property, 2023, "RELEASED", "2024-04-10T09:00:00Z");
    mieter11 = data.person("DelMieter11");
    jdbc.update("UPDATE person SET email = 'm11@example.org' WHERE id = ?", mieter11);
    lease = data.lease(property, "V-DEL-11", START, END, mieter11);
  }

  @AfterEach
  void cleanUp() {
    jdbc.execute("ALTER TABLE person DROP CONSTRAINT IF EXISTS ck_test_failure");
    jdbc.execute("DROP TRIGGER IF EXISTS tr_test_new_lease ON person");
    jdbc.update(
        "UPDATE system_parameter SET param_value = '24'"
            + " WHERE param_key = 'admin.retention.person-months'");
    jdbc.update("DELETE FROM co2_cost");
    String leases = "(SELECT id FROM lease WHERE lease_number LIKE 'V-DEL-%')";
    String properties = "(SELECT id FROM property WHERE name = 'Löschlaufhaus')";
    jdbc.update("DELETE FROM deletion_run");
    jdbc.update(
        "DELETE FROM audit_log WHERE action IN ('DELETION_RUN_EXECUTED', 'EXPORT_CREATED')");
    jdbc.update("DELETE FROM payment_allocation");
    jdbc.update("DELETE FROM payment WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM charge WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM party_settlement WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM settlement_period WHERE property_id IN " + properties);
    List<Long> persons =
        jdbc.queryForList(
            "DELETE FROM lease_party WHERE lease_id IN " + leases + " RETURNING person_id",
            Long.class);
    jdbc.update("DELETE FROM lease_unit WHERE lease_id IN " + leases);
    jdbc.update("DELETE FROM lease WHERE lease_number LIKE 'V-DEL-%'");
    persons.forEach(id -> jdbc.update("DELETE FROM person WHERE id = ?", id));
    jdbc.update("DELETE FROM rental_unit WHERE property_id IN " + properties);
    jdbc.update("DELETE FROM property WHERE name = 'Löschlaufhaus'");
  }

  private void detect() throws Exception {
    mvc.perform(post("/admin/deletions/detect").with(user("chef").roles("ADMIN")).with(csrf()))
        .andExpect(redirectedUrl("/admin/deletions"));
  }

  private Map<String, Object> run() {
    return jdbc.queryForMap(
        "SELECT id, version, status, confirmed_by, confirmed_at, affected_count,"
            + " details::text AS details FROM deletion_run");
  }

  /** Sends a decision and returns the flash messages. */
  private Map<String, ?> decide(String action, Map<String, Object> run, String login)
      throws Exception {
    return mvc.perform(
            post("/admin/deletions/" + run.get("id") + "/" + action)
                .param("version", run.get("version").toString())
                .with(user(login).roles("ADMIN"))
                .with(csrf()))
        .andExpect(redirectedUrl("/admin/deletions"))
        .andReturn()
        .getFlashMap();
  }

  private Map<String, Object> person(long id) {
    return jdbc.queryForMap("SELECT last_name, email, anonymized_on FROM person WHERE id = ?", id);
  }

  private LocalDate leaseAnonymizedOn(long id) {
    return jdbc.queryForObject("SELECT anonymized_on FROM lease WHERE id = ?", LocalDate.class, id);
  }

  @Test
  @DisplayName(
      "T-24: confirmed, Mieter11 is anonymized, the letter stays stored, the run is logged")
  void confirmsEndToEnd() throws Exception {
    data.partySettlement(property, 2023, lease, pdfs.save("settlement", LETTER, 1, lease));
    data.payment(lease, LocalDate.of(2023, 7, 1), "12.50");
    jdbc.update("UPDATE payment SET remittance_info = 'DelMieter11' WHERE lease_id = ?", lease);
    detect();
    mvc.perform(get("/admin/deletions").with(user("chef").roles("ADMIN")))
        .andExpect(content().string(containsString("DelMieter11")));

    Map<String, ?> flash = decide("confirm", run(), "chef");

    assertThat(flash.get("success"))
        .isEqualTo("Löschlauf ausgeführt: 1 Person und 1 Vertrag anonymisiert.");
    assertThat(person(mieter11).get("last_name")).isNotEqualTo("DelMieter11");
    assertThat(person(mieter11)).containsEntry("email", null);
    assertThat(person(mieter11).get("anonymized_on")).isNotNull();
    assertThat(leaseAnonymizedOn(lease)).isNotNull();
    assertThat(run())
        .containsEntry("status", "EXECUTED")
        .containsEntry("confirmed_by", "chef")
        .containsEntry("affected_count", 1);
    assertThat(run().get("confirmed_at")).isNotNull();

    long period =
        jdbc.queryForObject(
            "SELECT id FROM settlement_period WHERE property_id = ?", Long.class, property);
    mvc.perform(
            get("/settlements/{p}/letters/{l}.pdf", period, lease)
                .with(user("chef").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().bytes(LETTER));

    String runId = run().get("id").toString();
    String entry = " FROM audit_log WHERE action = 'DELETION_RUN_EXECUTED' AND object_id = ?";
    await()
        .atMost(Duration.ofSeconds(10))
        .until(() -> jdbc.queryForObject("SELECT count(*)" + entry, Integer.class, runId) == 1);
    assertThat(jdbc.queryForObject("SELECT details::text" + entry, String.class, runId))
        .isEqualTo(
            "{\"leases\": \"1\", \"persons\": \"1\", \"skipped\": \"0\", \"remaining\": \"0\"}");
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() ->
            assertThat(
                    jdbc.queryForObject(
                        "SELECT remittance_info FROM payment WHERE lease_id = ?",
                        String.class,
                        lease))
                .as("the ledger anonymizes the payments of the lease")
                .isNull());
  }

  @Test
  @DisplayName("F-82: persons who are not due any more are skipped and reported")
  void skipsNoLongerDue() throws Exception {
    long rentsAgain = data.person("DelRentsAgain");
    long oldLease = data.lease(property, "V-DEL-12", START, END, rentsAgain);
    long owes = data.person("DelOwes");
    long owingLease = data.lease(property, "V-DEL-13", START, END, owes);
    detect();
    data.lease(property, "V-DEL-14", LocalDate.of(2026, 1, 1), null, rentsAgain);
    data.charge(owingLease, LocalDate.of(2023, 6, 5), "500.00");

    Map<String, ?> flash = decide("confirm", run(), "chef");

    assertThat(flash.get("success").toString())
        .contains("1 Person und 1 Vertrag anonymisiert")
        .contains("Übersprungen, weil nicht mehr fällig: 2 Personen.");
    assertThat(person(mieter11).get("anonymized_on")).isNotNull();
    assertThat(person(rentsAgain)).containsEntry("last_name", "DelRentsAgain");
    assertThat(person(owes)).containsEntry("last_name", "DelOwes");
    assertThat(leaseAnonymizedOn(oldLease)).isNull();
    assertThat(leaseAnonymizedOn(owingLease)).isNull();
    assertThat(run()).containsEntry("affected_count", 1);
    assertThat(run().get("details").toString())
        .contains("\"skippedPersonIds\": [" + rentsAgain + ", " + owes + "]");
  }

  @Test
  @DisplayName(
      "F-82: a person due since the detection is not touched, nor a lease shared with them")
  void doesNotTouchUnconfirmedPersons() throws Exception {
    long partner = data.person("DelPartner");
    long shared = data.lease(property, "V-DEL-15", START, END, mieter11, partner);
    data.charge(data.lease(property, "V-DEL-16", START, END, partner), END, "10.00");
    detect();
    jdbc.update("DELETE FROM charge"); // paid: the partner is due now, but was not on the list

    decide("confirm", run(), "chef");

    assertThat(person(mieter11).get("anonymized_on")).isNotNull();
    assertThat(leaseAnonymizedOn(lease)).isNotNull();
    assertThat(person(partner)).containsEntry("last_name", "DelPartner");
    assertThat(leaseAnonymizedOn(shared)).isNull();
  }

  @Test
  @DisplayName("F-82: if one person fails, nobody is anonymized and the run stays open")
  void rollsBackAsAWhole() throws Exception {
    long second = data.person("DelSecond");
    data.lease(property, "V-DEL-17", START, END, second);
    detect();
    jdbc.execute(
        "ALTER TABLE person ADD CONSTRAINT ck_test_failure CHECK (id <> "
            + second
            + " OR anonymized_on IS NULL)");

    Map<String, ?> flash = decide("confirm", run(), "chef");

    assertThat(flash.get("error"))
        .isEqualTo("Der Löschlauf ist fehlgeschlagen. Es wurde nichts anonymisiert.");
    assertThat(person(mieter11)).containsEntry("last_name", "DelMieter11");
    assertThat(leaseAnonymizedOn(lease)).isNull();
    assertThat(run())
        .containsEntry("status", "PROPOSED")
        .containsEntry("confirmed_by", null)
        .containsEntry("affected_count", 2);
  }

  @Test
  @DisplayName("F-82: a person who gets a new lease during the run stops it, nobody is anonymized")
  void newLeaseDuringTheRun() throws Exception {
    long running =
        data.lease(property, "V-DEL-19", LocalDate.of(2026, 1, 1), null, data.person("DelRunning"));
    detect();
    // stands for a clerk who saves the lease between the check and the lock on the person
    jdbc.execute(
        "CREATE OR REPLACE FUNCTION test_new_lease() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " INSERT INTO lease_party (lease_id, person_id, party_role, valid_from) VALUES ("
            + running
            + ", NEW.id, 'CO_TENANT', '2026-01-01'); RETURN NEW; END $$");
    jdbc.execute(
        "CREATE TRIGGER tr_test_new_lease AFTER UPDATE ON person FOR EACH ROW"
            + " EXECUTE FUNCTION test_new_lease()");

    assertThat(decide("confirm", run(), "chef").get("error").toString())
        .contains("wurde gerade geändert", "Es wurde nichts anonymisiert.");
    assertThat(person(mieter11)).containsEntry("last_name", "DelMieter11");
    assertThat(leaseAnonymizedOn(lease)).isNull();
    assertThat(run()).containsEntry("status", "PROPOSED");
  }

  /** Stands for a clerk who adds the person to a lease between the check and the lock. */
  private void addedToLeaseDuringTheRun(long leaseId, String validFrom) {
    addedDuringTheRun(leaseId, "NEW.id", validFrom);
  }

  /** Stands for a clerk who adds a party to a lease between the check and the lock. */
  private void addedDuringTheRun(long leaseId, String personId, String validFrom) {
    jdbc.execute(
        "CREATE OR REPLACE FUNCTION test_new_lease() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN"
            + " INSERT INTO lease_party (lease_id, person_id, party_role, valid_from) VALUES ("
            + leaseId
            + ", "
            + personId
            + ", 'CO_TENANT', '"
            + validFrom
            + "'); RETURN NEW; END $$");
    jdbc.execute(
        "CREATE TRIGGER tr_test_new_lease AFTER UPDATE ON person FOR EACH ROW"
            + " EXECUTE FUNCTION test_new_lease()");
  }

  private void assertNothingAnonymized(Map<String, ?> flash) {
    assertThat(flash.get("error").toString())
        .contains("wurde gerade geändert", "Es wurde nichts anonymisiert.");
    assertThat(person(mieter11)).containsEntry("last_name", "DelMieter11");
    assertThat(leaseAnonymizedOn(lease)).isNull();
    assertThat(run()).containsEntry("status", "PROPOSED");
  }

  @Test
  @DisplayName("F-82: a person added to an ended, not yet settled lease during the run stops it")
  void addedToUnsettledEndedLease() throws Exception {
    long unsettled =
        data.lease(
            property,
            "V-DEL-20",
            LocalDate.of(2024, 1, 1),
            LocalDate.of(2024, 6, 30),
            data.person("DelUnsettled"));
    detect();
    addedToLeaseDuringTheRun(unsettled, "2024-01-01");

    assertNothingAnonymized(decide("confirm", run(), "chef"));
    assertThat(leaseAnonymizedOn(unsettled)).isNull();
  }

  @Test
  @DisplayName(
      "F-82: a person added during the run to an ended lease of anonymized persons stops it,"
          + " so that lease does not keep their data")
  void addedToLeaseOfAnonymizedPersons() throws Exception {
    long gone = data.person("DelGone");
    long settled = data.lease(property, "V-DEL-21", START, END, gone);
    jdbc.update("UPDATE person SET anonymized_on = '2025-12-01' WHERE id = ?", gone);
    detect();
    addedToLeaseDuringTheRun(settled, "2020-01-01");

    assertNothingAnonymized(decide("confirm", run(), "chef"));
    assertThat(leaseAnonymizedOn(settled)).isNull();
  }

  @Test
  @DisplayName("F-82: a person who is not on the list and is added to a lease of the run stops it")
  void otherPersonAddedToLeaseOfTheRun() throws Exception {
    long newcomer = data.person("DelNewcomer");
    data.lease(property, "V-DEL-24", LocalDate.of(2026, 1, 1), null, newcomer);
    detect();
    addedDuringTheRun(lease, Long.toString(newcomer), "2023-01-01");

    assertNothingAnonymized(decide("confirm", run(), "chef"));
  }

  @Test
  @DisplayName(
      "F-82: a person added during the run to a settled lease that waits for a co-tenant is"
          + " still anonymized, as the detection would have proposed")
  void addedToLeaseWaitingForCoTenant() throws Exception {
    long stays = data.person("DelStays");
    long waiting = data.lease(property, "V-DEL-22", START, END, stays);
    data.charge(data.lease(property, "V-DEL-23", START, END, stays), END, "10.00");
    detect();
    addedToLeaseDuringTheRun(waiting, "2020-01-01");

    assertThat(decide("confirm", run(), "chef").get("success").toString())
        .contains("1 Person und 1 Vertrag anonymisiert");
    assertThat(person(mieter11).get("anonymized_on")).isNotNull();
    assertThat(leaseAnonymizedOn(waiting)).isNull();
  }

  @Test
  @DisplayName("F-82: an invalid retention parameter stops the run with a hint")
  void invalidParameter() throws Exception {
    detect();
    jdbc.update(
        "UPDATE system_parameter SET param_value = 'x'"
            + " WHERE param_key = 'admin.retention.person-months'");

    assertThat(decide("confirm", run(), "chef").get("error").toString())
        .contains("admin.retention.person-months", "Es wurde nichts anonymisiert.");
    assertThat(run()).containsEntry("status", "PROPOSED");
  }

  @Test
  @DisplayName("F-82: if nobody is due any more, the run ends with 0 anonymized persons")
  void everyoneSkipped() throws Exception {
    detect();
    data.charge(lease, LocalDate.of(2023, 6, 5), "500.00");

    assertThat(decide("confirm", run(), "chef").get("success").toString())
        .contains("0 Personen und 0 Verträge anonymisiert", "nicht mehr fällig: 1 Person.");
    assertThat(run()).containsEntry("status", "EXECUTED").containsEntry("affected_count", 0);
    assertThat(person(mieter11).get("anonymized_on")).isNull();
  }

  @Test
  @DisplayName("F-82: the run can still be decided if the letters of a period can't be checked")
  void lettersCannotBeChecked() throws Exception {
    data.partySettlement(property, 2023, lease, "settlement/1.pdf");
    detect();
    // CO2 costs of 2023, then the heating was changed to wood: costs refuses to split them
    jdbc.update("UPDATE property SET fuel_type = 'Holzpellets' WHERE id = ?", property);
    jdbc.update(
        "INSERT INTO co2_cost (property_id, year, amount, emissions_kg) VALUES (?, 2023, 100, 900)",
        property);

    mvc.perform(get("/admin/deletions").with(user("chef").roles("ADMIN")))
        .andExpect(status().isOk())
        .andExpect(content().string(containsString("Schreiben nicht prüfbar: 2023")))
        .andExpect(content().string(containsString("Verwerfen")));
  }

  @Test
  @DisplayName("F-82: discarding a run changes nothing but its status")
  void cancels() throws Exception {
    detect();

    Map<String, ?> flash = decide("cancel", run(), "chefin");

    assertThat(flash.get("success").toString()).contains("verworfen");
    assertThat(run())
        .containsEntry("status", "CANCELLED")
        .containsEntry("confirmed_by", "chefin")
        .containsEntry("affected_count", 0);
    assertThat(person(mieter11)).containsEntry("last_name", "DelMieter11");
    assertThat(leaseAnonymizedOn(lease)).isNull();
    mvc.perform(get("/admin/deletions").with(user("chef").roles("ADMIN")))
        .andExpect(content().string(containsString("Verworfen")));
  }

  @Test
  @DisplayName("F-85: two administrators decide the same run at once: the second one is rejected")
  void concurrentDecisions() throws Exception {
    detect();
    Map<String, Object> seen = run();
    CyclicBarrier start = new CyclicBarrier(2);

    CompletableFuture<Map<String, ?>> confirm =
        CompletableFuture.supplyAsync(() -> decideAt(start, "confirm", seen, "chef"));
    CompletableFuture<Map<String, ?>> cancel =
        CompletableFuture.supplyAsync(() -> decideAt(start, "cancel", seen, "chefin"));
    List<Map<String, ?>> results =
        List.of(confirm.get(60, TimeUnit.SECONDS), cancel.get(60, TimeUnit.SECONDS));

    assertThat(results).filteredOn(flash -> flash.containsKey("success")).hasSize(1);
    assertThat(results)
        .filteredOn(flash -> flash.containsKey("error"))
        .singleElement()
        .satisfies(flash ->
            assertThat(flash.get("error"))
                .isEqualTo(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE));
    boolean confirmed = confirm.get().containsKey("success");
    assertThat(run()).containsEntry("status", confirmed ? "EXECUTED" : "CANCELLED");
    assertThat(leaseAnonymizedOn(lease) != null).isEqualTo(confirmed);
  }

  private Map<String, ?> decideAt(
      CyclicBarrier start, String action, Map<String, Object> run, String login) {
    try {
      start.await(10, TimeUnit.SECONDS);
      return decide(action, run, login);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("F-85: a list that was replaced by a new detection can't be confirmed unseen")
  void replacedListIsRejected() throws Exception {
    detect();
    Map<String, Object> seen = run();
    data.lease(property, "V-DEL-18", START, END, data.person("DelNew"));
    detect();

    assertThat(decide("confirm", seen, "chef").get("error"))
        .isEqualTo(GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    assertThat(person(mieter11).get("anonymized_on")).isNull();
    assertThat(run()).containsEntry("status", "PROPOSED");
  }
}
