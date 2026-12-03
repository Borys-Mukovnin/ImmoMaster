package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.IbanEncryptionConverter;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** #137: create, change and delete persons, letter address. Rolled back, except the audit test. */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PersonMaintenanceIntegrationTests.KEY)
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(username = "clerk", roles = "CLERK")
class PersonMaintenanceIntegrationTests {

  /** Test-only key (Base64 of 32 bytes), as in the other IBAN tests. */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN = "DE89370400440532013000";

  @Autowired PersonService persons;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;

  @Test
  @DisplayName("F-04: a new person keeps all fields")
  void create() {
    PersonData data = full("M-1");

    long id = persons.create(data);
    entityManager.clear();

    PersonDetails details = persons.findDetails(id).orElseThrow();
    assertThat(details.data()).isEqualTo(data);
    assertThat(details.anonymizedOn()).isNull();
  }

  @Test
  @DisplayName("F-04: all fields can be changed; without a number the current one stays")
  void update() {
    long id = persons.create(full("M-1"));

    persons.update(id, named(null, null, null, "Neu"), version(id));
    entityManager.clear();

    assertThat(persons.findDetails(id).orElseThrow().data())
        .isEqualTo(named("M-1", null, null, "Neu"));
  }

  @Test
  @DisplayName("F-04: saving a person without changes doesn't create a new version")
  void updateWithoutChanges() {
    long id = persons.create(full("M-1"));
    entityManager.clear();
    PersonDetails before = persons.findDetails(id).orElseThrow();

    persons.update(id, before.data(), before.version());

    assertThat(version(id)).isEqualTo(before.version());
  }

  @Test
  @DisplayName("BR-06/BR-11: the service rejects invalid fields, whoever calls it")
  void rejectsInvalidFields() {
    long id = persons.create(full("M-1"));
    long version = version(id);
    PersonData invalid = named("M-2", null, null, null);

    assertThatThrownBy(() -> persons.create(invalid))
        .isInstanceOf(ConstraintViolationException.class)
        .hasMessageContaining("Bitte einen Nachnamen angeben.");
    assertThatThrownBy(() -> persons.update(id, invalid, version))
        .isInstanceOf(ConstraintViolationException.class);
    assertThatThrownBy(() -> persons.create(withIban("DE88370400440532013000")))
        .isInstanceOf(ConstraintViolationException.class)
        .hasMessageContaining("Bitte eine gültige IBAN angeben");
  }

  @Test
  @DisplayName("F-83: the person number is unique ignoring case, and can be looked up that way")
  void uniqueNumber() {
    long first = persons.create(full("M-1"));
    long second = persons.create(full("M-2"));
    long version = version(second);

    assertThatThrownBy(() -> persons.create(full("m-1")))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Personennummer „m-1“ ist schon an eine andere Person vergeben.");
    assertThatThrownBy(() -> persons.update(second, full("M-1"), version))
        .isInstanceOf(BusinessException.class);
    persons.update(first, full("m-1"), version(first)); // its own number in another case

    assertThat(persons.findByPersonNumber(" M-1 ").orElseThrow().id()).isEqualTo(first);
    assertThat(persons.findByPersonNumber("M-9")).isEmpty();
    assertThat(persons.findByPersonNumber(" ")).isEmpty();
    assertThat(persons.findByPersonNumber(null)).isEmpty();
  }

  @Test
  @DisplayName("F-04: a generated person number skips numbers that are already taken")
  void generatedNumber() {
    String first = number(persons.create(named(null, null, null, "Eins")));
    assertThat(first).matches("P-\\d{4,}");
    long next = Long.parseLong(first.substring(2)) + 1;
    persons.create(named("p-" + next, null, null, "Importiert"));

    String second = number(persons.create(named(null, null, null, "Zwei")));

    assertThat(second).isEqualTo("P-" + (next + 1));
  }

  @Test
  @DisplayName("F-04: rows inserted without a number get a generated, unique one")
  void generatedNumberInDatabase() {
    String sql = "INSERT INTO person (last_name) VALUES ('Alt') RETURNING person_number";

    String first = jdbc.queryForObject(sql, String.class);

    assertThat(first).matches("P-\\d{4,}");
    assertThat(jdbc.queryForObject(sql, String.class)).matches("P-\\d{4,}").isNotEqualTo(first);
  }

  @Test
  @DisplayName("T-19: one letter to two persons names both, in the given order")
  void letterToSeveralPersons() {
    long first = persons.create(tenant("Frau", null, "Cécile", "Mieter14a"));
    long second = persons.create(tenant("Herr", null, "Damiano", "Mieter14b"));

    LetterRecipient letter = persons.letterRecipient(List.of(first, second));

    assertThat(letter.addressBlock())
        .containsExactly(
            "Frau Cécile Mieter14a, Herr Damiano Mieter14b",
            "Fachinformatikerstraße 31",
            "42651 Solingen");
    assertThat(letter.letterSalutation())
        .isEqualTo("Sehr geehrte Frau Mieter14a, sehr geehrter Herr Mieter14b,");
    assertThat(persons.letterRecipient(List.of(second, first)).letterSalutation())
        .isEqualTo("Sehr geehrter Herr Mieter14b, sehr geehrte Frau Mieter14a,");
  }

  @Test
  @DisplayName("T-13/F-04: salutation for one person, with title and without a known salutation")
  void letterToOnePerson() {
    assertThat(salutation("Herr", null, "Jörg", "Mieter4"))
        .isEqualTo("Sehr geehrter Herr Mieter4,");
    assertThat(salutation("frau", "Dr.", "Ada", "Muster"))
        .isEqualTo("Sehr geehrte Frau Dr. Muster,");
    assertThat(salutation(null, "Dr.", "Kim", "Muster")).isEqualTo("Guten Tag Dr. Kim Muster,");
    assertThat(salutation("Firma", null, null, "Muster GmbH")).isEqualTo("Guten Tag Muster GmbH,");
  }

  @Test
  @DisplayName("E-18: the letter goes to the first person with an address")
  void letterAddressOfFirstPersonWithAddress() {
    long without = persons.create(named(null, "Frau", "Ohne", "Adresse"));
    long with = persons.create(tenant("Herr", null, "Mit", "Adresse"));

    assertThat(persons.letterRecipient(List.of(without, with)).addressBlock())
        .containsExactly(
            "Frau Ohne Adresse, Herr Mit Adresse", "Fachinformatikerstraße 31", "42651 Solingen");
    assertThat(persons.letterRecipient(List.of(without)).addressBlock())
        .containsExactly("Frau Ohne Adresse");

    long onlyCity = persons.create(cityOnly());
    assertThat(persons.letterRecipient(List.of(onlyCity, with)).addressBlock())
        .containsExactly(
            "Nur Ort, Herr Mit Adresse", "Fachinformatikerstraße 31", "42651 Solingen");
    assertThat(persons.letterRecipient(List.of(onlyCity)).addressBlock())
        .containsExactly("Nur Ort", "Köln");
  }

  @Test
  @DisplayName("F-04: neutral and gendered salutations can be mixed in one letter")
  void mixedSalutations() {
    long first = persons.create(tenant("Frau", null, "Ada", "Muster"));
    long second = persons.create(tenant(null, null, "Kim", "Beispiel"));

    assertThat(persons.letterRecipient(List.of(first, second)).letterSalutation())
        .isEqualTo("Sehr geehrte Frau Muster, guten Tag Kim Beispiel,");
    assertThat(persons.letterRecipient(List.of(second, first)).letterSalutation())
        .isEqualTo("Guten Tag Kim Beispiel, sehr geehrte Frau Muster,");
  }

  @Test
  @DisplayName("F-04: a letter never silently misses a person")
  void letterToUnknownPerson() {
    long known = persons.create(full("M-1"));

    assertThatThrownBy(() -> persons.letterRecipient(List.of(known, -1L)))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Person wurde nicht gefunden.");
    assertThatIllegalArgumentException().isThrownBy(() -> persons.letterRecipient(List.of()));
  }

  @Test
  @DisplayName("BR-10: a person without a lease can be deleted")
  void delete() {
    long id = persons.create(full("M-1"));

    persons.delete(id, version(id));

    assertThat(persons.findById(id)).isEmpty();
  }

  @Test
  @DisplayName("BR-10: deleting a party of a lease is rejected with a hint to the deletion run")
  void deleteWithLease() {
    long id = persons.create(full("M-1"));
    long version = version(id);
    Long lease =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('PM-1', 'RESIDENTIAL', DATE '2025-01-01') RETURNING id",
            Long.class);
    jdbc.update(
        "INSERT INTO lease_party (lease_id, person_id, party_role, valid_from)"
            + " VALUES (?, ?, 'MAIN_TENANT', DATE '2025-01-01')",
        lease,
        id);

    assertThatThrownBy(() -> persons.delete(id, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("kann nicht gelöscht werden")
        .hasMessageContaining("Löschlauf");
  }

  @Test
  @DisplayName("F-82: an anonymized person can be read but no longer changed")
  void anonymized() {
    long id =
        jdbc.queryForObject(
            "INSERT INTO person (last_name, anonymized_on) VALUES ('anonymisiert', '2026-01-31')"
                + " RETURNING id",
            Long.class);

    assertThat(persons.findDetails(id).orElseThrow().anonymizedOn())
        .isEqualTo(LocalDate.of(2026, 1, 31));
    assertThatThrownBy(() -> persons.update(id, full("M-1"), 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Person wurde anonymisiert und kann nicht mehr geändert werden.");
  }

  @Test
  @DisplayName("F-85: a stale version is rejected for every change")
  void staleVersion() {
    long id = persons.create(full("M-1"));
    long stale = version(id);
    persons.update(id, named(null, null, null, "Neu"), stale);

    assertThatThrownBy(() -> persons.update(id, full("M-1"), stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> persons.delete(id, stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(persons.findDetails(id).orElseThrow().data().lastName()).isEqualTo("Neu");
  }

  @Test
  @DisplayName("F-04: changing an unknown person is rejected with a German message")
  void unknownPerson() {
    assertThatThrownBy(() -> persons.update(-1, full("M-1"), 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Person wurde nicht gefunden.");
    assertThat(persons.findDetails(-1)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: MANAGEMENT reads with a masked IBAN and can't write")
  void management() {
    long id = insertWithIban();

    assertThat(persons.findDetails(id).orElseThrow().data().iban()).isEqualTo("DE** … 3000");
    assertThatThrownBy(() -> persons.create(full("M-1"))).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> persons.update(id, full("M-1"), 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> persons.delete(id, 0)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithAnonymousUser
  @DisplayName("3.3.1: without a role nobody reads the details of a person")
  void anonymous() {
    long id = insertWithIban();

    assertThatThrownBy(() -> persons.findDetails(id)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("3.3.1: ADMIN writes and sees the IBAN in clear text")
  void admin() {
    long id = persons.create(full("M-1"));

    assertThat(persons.findDetails(id).orElseThrow().data().iban()).isEqualTo(IBAN);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("F-81/3.6: changes are audited with user and number, the IBAN is stored encrypted")
  void auditedAndEncrypted() {
    long id = persons.create(full("M-AUDIT"));
    try {
      persons.update(id, named("M-AUDIT2", null, null, "Neu"), version(id));

      Map<String, Object> row = jdbc.queryForMap("SELECT * FROM person WHERE id = ?", id);
      assertThat(row.get("created_by")).isEqualTo("clerk");
      assertThat(row.get("modified_by")).isEqualTo("clerk");
      List<Map<String, Object>> history =
          jdbc.queryForList("SELECT * FROM person_aud WHERE id = ? ORDER BY rev", id);
      assertThat(history)
          .extracting(r -> r.get("person_number"))
          .containsExactly("M-AUDIT", "M-AUDIT2");
      assertThat((String) history.getFirst().get("iban")).isNotBlank().doesNotContain("3704");
      assertThat(history.getFirst().get("birth_date")).hasToString("1980-02-29");
    } finally {
      jdbc.update("DELETE FROM person_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM person WHERE id = ?", id);
    }
  }

  private String salutation(String salutation, String title, String firstName, String lastName) {
    long id = persons.create(tenant(salutation, title, firstName, lastName));
    return persons.letterRecipient(List.of(id)).letterSalutation();
  }

  private long version(long id) {
    return persons.findDetails(id).orElseThrow().version();
  }

  private String number(long id) {
    return persons.findDetails(id).orElseThrow().data().personNumber();
  }

  /** Inserts a person with an encrypted IBAN without needing write permission. */
  private long insertWithIban() {
    String encrypted = new IbanEncryptionConverter(KEY).convertToDatabaseColumn(IBAN);
    return jdbc.queryForObject(
        "INSERT INTO person (last_name, iban) VALUES ('Mieter4', ?) RETURNING id",
        Long.class,
        encrypted);
  }

  private static PersonData full(String personNumber) {
    return new PersonData(
        personNumber,
        "Frau",
        "Dr.",
        "Cécile",
        "Mieter14a",
        LocalDate.of(1980, 2, 29),
        "0212 123456",
        "0170 1234567",
        "mieter14a@example.org",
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

  private static PersonData named(
      String personNumber, String salutation, String firstName, String lastName) {
    return new PersonData(
        personNumber,
        salutation,
        null,
        firstName,
        lastName,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        false,
        null,
        null);
  }

  private static PersonData withIban(String iban) {
    return new PersonData(
        null, null, null, null, "Mieter4", null, null, null, null, null, null, null, null, iban,
        null, false, null, null);
  }

  private static PersonData cityOnly() {
    return new PersonData(
        null, null, null, "Nur", "Ort", null, null, null, null, null, null, null, "Köln", null,
        null, false, null, null);
  }

  private static PersonData tenant(
      String salutation, String title, String firstName, String lastName) {
    return new PersonData(
        null,
        salutation,
        title,
        firstName,
        lastName,
        null,
        null,
        null,
        null,
        "Fachinformatikerstraße",
        "31",
        "42651",
        "Solingen",
        null,
        null,
        false,
        null,
        null);
  }
}
