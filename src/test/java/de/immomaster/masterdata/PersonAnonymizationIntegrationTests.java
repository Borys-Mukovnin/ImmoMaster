package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * #39: anonymize former tenants. Every call commits, because Envers writes the history at commit;
 * the rows are removed after each test.
 */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PersonMaintenanceIntegrationTests.KEY)
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin", roles = "ADMIN")
class PersonAnonymizationIntegrationTests {

  private static final String IBAN = "DE89370400440532013000";
  private static final LocalDate RUN_DAY = LocalDate.of(2026, 12, 1);
  private static final String TEST_LEASES = "SELECT id FROM lease WHERE lease_number = 'T-39'";

  @Autowired PersonService persons;
  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate transaction;

  private final List<Long> created = new ArrayList<>();

  @AfterEach
  void cleanUp() {
    jdbc.update("DELETE FROM lease_party WHERE lease_id IN (" + TEST_LEASES + ")");
    jdbc.update("DELETE FROM lease WHERE lease_number = 'T-39'");
    created.forEach(id -> {
      jdbc.update("DELETE FROM person_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM person WHERE id = ?", id);
    });
  }

  @Test
  @DisplayName("F-82/T-24: no personal data is left in the person or any revision")
  void anonymize() {
    long id = create("M-11", "Mieter11");
    persons.update(id, tenant("M-11a", "Mieter11-Neu"), version(id));

    assertThat(persons.anonymize(id, RUN_DAY)).isTrue();

    Map<String, Object> row = jdbc.queryForMap("SELECT * FROM person WHERE id = ?", id);
    assertNoPersonalData(row, id);
    assertThat(row.get("anonymized_on")).hasToString("2026-12-01");
    List<Map<String, Object>> history = history(id);
    assertThat(history).as("created, changed, anonymized").hasSize(3);
    assertThat(history).allSatisfy(revision -> assertNoPersonalData(revision, id));
    assertThat(history.get(1).get("modified_by")).as("F-81: who changed it").isEqualTo("admin");
    assertThat(history.get(1).get("modified_at")).as("F-81: and when").isNotNull();
    assertThat(revisionUsers(id)).containsExactly("admin", "admin", "admin");
  }

  @Test
  @DisplayName("F-82: changes earlier in the same transaction leave no personal data either")
  void sameTransaction() {
    long id = create("M-11", "Mieter11");
    long version = version(id);

    transaction.executeWithoutResult(status -> {
      persons.update(id, tenant("M-11a", "Mieter11-Neu"), version);
      persons.anonymize(id, RUN_DAY);
    });

    assertNoPersonalData(jdbc.queryForMap("SELECT * FROM person WHERE id = ?", id), id);
    assertThat(history(id)).isNotEmpty().allSatisfy(revision -> assertNoPersonalData(revision, id));
  }

  @Test
  @DisplayName("F-82: an anonymized person keeps the ID, but is not found or changed any more")
  void afterwards() {
    long id = create("M-11", "Mieter11");
    persons.anonymize(id, RUN_DAY);

    PersonSummary summary = persons.findById(id).orElseThrow();
    assertThat(summary.anonymized()).isTrue();
    assertThat(summary.displayName()).isEqualTo("Anonymisiert");
    assertThat(summary.addressBlock()).containsExactly("Anonymisiert");
    assertThat(persons.findByPersonNumber("M-11")).isEmpty();
    assertThat(persons.findByIban(IBAN)).isEmpty();
    assertThat(persons.search("Anonymisiert", 10)).isEmpty();
    long version = version(id);
    assertThatThrownBy(() -> persons.update(id, tenant("M-11", "Mieter11"), version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("wurde anonymisiert");
  }

  @Test
  @DisplayName("F-82: the links to leases stay, so settlements remain complete")
  void keepsLeaseLinks() {
    long id = create("M-11", "Mieter11");
    jdbc.update(
        "INSERT INTO lease (lease_number, lease_type, start_date, end_date)"
            + " VALUES ('T-39', 'RESIDENTIAL', DATE '2020-01-01', DATE '2023-06-30')");
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (("
            + TEST_LEASES
            + "), ?, 'MAIN_TENANT', DATE '2020-01-01')",
        id);

    persons.anonymize(id, RUN_DAY);

    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM lease_party WHERE person_id = ?", Long.class, id))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("F-82: anonymizing twice changes nothing and keeps the first day")
  void idempotent() {
    long id = create("M-11", "Mieter11");
    persons.anonymize(id, RUN_DAY);
    long version = version(id);

    assertThat(persons.anonymize(id, RUN_DAY.plusMonths(1))).isFalse();

    PersonDetails details = persons.findDetails(id).orElseThrow();
    assertThat(details.anonymizedOn()).isEqualTo(RUN_DAY);
    assertThat(details.version()).isEqualTo(version);
  }

  @Test
  @DisplayName("F-82: other persons and their history are untouched")
  void othersUntouched() {
    long other = create("M-12", "Mieter12");
    long id = create("M-11", "Mieter11");

    persons.anonymize(id, RUN_DAY);

    assertThat(persons.findDetails(other).orElseThrow().data().lastName()).isEqualTo("Mieter12");
    assertThat(history(other).getFirst()).containsEntry("last_name", "Mieter12");
  }

  @Test
  @DisplayName("F-82: if the deletion run fails, the person and the history keep their data")
  void joinsTheCallersTransaction() {
    long id = create("M-11", "Mieter11");

    transaction.executeWithoutResult(status -> {
      persons.anonymize(id, RUN_DAY);
      status.setRollbackOnly();
    });

    assertThat(persons.findDetails(id).orElseThrow().data().lastName()).isEqualTo("Mieter11");
    assertThat(history(id)).hasSize(1);
    assertThat(history(id).getFirst()).containsEntry("last_name", "Mieter11");
  }

  @Test
  @DisplayName("3.7: deleting a person also removes the personal data from the history")
  void deleteClearsHistory() {
    long id = create("M-13", "Interessent");

    persons.delete(id, version(id));

    List<Map<String, Object>> history = history(id);
    assertThat(history).as("created, deleted").hasSize(2);
    assertThat(history.getFirst()).containsEntry("last_name", "Anonymisiert");
    assertThat(history).allSatisfy(revision -> assertNoPersonalData(revision, id));
    assertThat(revisionUsers(id)).as("F-81: who deleted it").containsExactly("admin", "admin");
  }

  @Test
  @DisplayName("F-82: an unknown person is rejected with a German message")
  void unknownPerson() {
    assertThatThrownBy(() -> persons.anonymize(-1, RUN_DAY))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Person wurde nicht gefunden.");
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("3.3.1: only administrators anonymize")
  void clerkDenied() {
    assertThatThrownBy(() -> persons.anonymize(1, RUN_DAY))
        .isInstanceOf(AccessDeniedException.class);
  }

  /** Lists what may stay, so a personal field added later fails here until it is anonymized too. */
  private static void assertNoPersonalData(Map<String, Object> row, long id) {
    assertThat(row)
        .allSatisfy((column, value) -> {
          switch (column) {
            case "id", "rev", "revtype", "version", "anonymized_on" -> {}
            case "created_at", "created_by", "modified_at", "modified_by" -> {}
            case "last_name" -> assertThat(value).as(column).isIn("Anonymisiert", null);
            case "person_number" -> assertThat(value).as(column).isIn("ANONYM-" + id, null);
            case "direct_debit_mandate" -> assertThat(value).as(column).isIn(false, null);
            default -> assertThat(value).as(column).isNull();
          }
        });
  }

  private long create(String personNumber, String lastName) {
    long id = persons.create(tenant(personNumber, lastName));
    created.add(id);
    return id;
  }

  private List<Map<String, Object>> history(long id) {
    return jdbc.queryForList("SELECT * FROM person_aud WHERE id = ? ORDER BY rev", id);
  }

  private List<String> revisionUsers(long id) {
    return jdbc.queryForList(
        "SELECT r.username FROM person_aud p JOIN revinfo r ON r.rev = p.rev WHERE p.id = ?"
            + " ORDER BY p.rev",
        String.class,
        id);
  }

  private long version(long id) {
    return persons.findDetails(id).orElseThrow().version();
  }

  private static PersonData tenant(String personNumber, String lastName) {
    return new PersonData(
        personNumber,
        "Frau",
        "Dr.",
        "Cécile",
        lastName,
        LocalDate.of(1980, 2, 29),
        "0212 123456",
        "0170 1234567",
        "mieter@example.org",
        "Fachinformatikerstraße",
        "31",
        "42651",
        "Solingen",
        IBAN,
        "COBADEFFXXX",
        true,
        LocalDate.of(2025, 1, 2),
        "S. Muster");
  }
}
