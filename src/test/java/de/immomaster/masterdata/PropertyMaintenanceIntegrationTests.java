package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.iban.IbanEncryptionConverter;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** #135: create, change, deactivate and delete properties. Rolled back, except the audit test. */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PropertyMaintenanceIntegrationTests.KEY)
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
@Transactional
@WithMockUser(username = "clerk", roles = "CLERK")
class PropertyMaintenanceIntegrationTests {

  /** Test-only key (Base64 of 32 bytes), as in the other IBAN tests. */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN = "DE89370400440532013000";

  @Autowired PropertyService properties;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;
  @Autowired ApplicationEvents events;

  @Test
  @DisplayName("F-01: a new property keeps all its fields, is active and announced")
  void create() {
    PropertyData data = full("PM-1");

    long id = properties.create(data);
    entityManager.clear();

    PropertyDetails details = properties.findDetails(id).orElseThrow();
    assertThat(details.data())
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(data);
    assertThat(details.active()).isTrue();
    assertThat(properties.findActive()).extracting(PropertySummary::id).contains(id);
    assertThat(events.stream(PropertyChangedEvent.class))
        .containsExactly(new PropertyChangedEvent(id));
  }

  @Test
  @DisplayName("F-01: all fields can be changed; heating settings follow")
  void update() {
    long id = properties.create(full("PM-1"));

    properties.update(id, minimal("PM-2"), version(id));
    entityManager.clear();

    PropertyDetails details = properties.findDetails(id).orElseThrow();
    assertThat(details.data().code()).isEqualTo("PM-2");
    assertThat(details.data().landlord()).isNull();
    assertThat(details.data().bankAccountIban()).isNull();
    HeatingSettings heating = properties.heatingSettings(id).orElseThrow();
    assertThat(heating.heatingConsumptionShare()).isEqualByComparingTo("70");
    assertThat(heating.baseCostAllocationKey()).isEqualTo(BaseCostAllocationKey.AGT);
    assertThat(events.stream(PropertyChangedEvent.class)).hasSize(2);
  }

  @Test
  @DisplayName("F-01: saving a property without changes doesn't create a new version")
  void updateWithoutChanges() {
    long id = properties.create(full("PM-1"));
    entityManager.clear();
    PropertyDetails before = properties.findDetails(id).orElseThrow();

    properties.update(id, before.data(), before.version());

    assertThat(version(id)).isEqualTo(before.version());
  }

  @Test
  @DisplayName("BR-07/BR-06: the service rejects invalid fields, whoever calls it")
  void rejectsInvalidFields() {
    PropertyData valid = full("PM-1");
    PropertyData invalid =
        new PropertyData(
            valid.code(),
            valid.name(),
            valid.street(),
            valid.houseNumber(),
            valid.postalCode(),
            valid.city(),
            null,
            null,
            null,
            "DE88370400440532013000",
            null,
            null,
            null,
            null,
            new BigDecimal("75"),
            null);
    long id = properties.create(valid);
    long version = version(id);

    assertThatThrownBy(() -> properties.create(invalid))
        .isInstanceOfSatisfying(
            ConstraintViolationException.class,
            e -> assertThat(e.getConstraintViolations()).hasSize(2));
    assertThatThrownBy(() -> properties.update(id, invalid, version))
        .isInstanceOf(ConstraintViolationException.class);
  }

  @Test
  @DisplayName("F-01: the code is unique ignoring case, and can be looked up that way")
  void uniqueCode() {
    long first = properties.create(minimal("PM-1"));
    long second = properties.create(minimal("PM-2"));

    assertThatThrownBy(() -> properties.create(minimal("pm-1")))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Das Kürzel „pm-1“ ist schon an eine andere Liegenschaft vergeben.");
    assertThatThrownBy(() -> properties.update(second, minimal("PM-1"), version(second)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("schon an eine andere Liegenschaft vergeben");
    properties.update(first, minimal("pm-1"), version(first)); // its own code in another case

    assertThat(properties.findByCode(" Pm-1 ").orElseThrow().id()).isEqualTo(first);
    assertThat(properties.findByCode("PM-9")).isEmpty();
    assertThat(properties.findByCode(" ")).isEmpty();
    assertThat(properties.findByCode(null)).isEmpty();
  }

  @Test
  @DisplayName("F-01: rows inserted without a code get a generated, unique one")
  void generatedCode() {
    String sql =
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES ('Alt', 'Teststraße', '1', '42651', 'Solingen') RETURNING code";

    String first = jdbc.queryForObject(sql, String.class);
    String second = jdbc.queryForObject(sql, String.class);

    assertThat(first).matches("L-\\d+");
    assertThat(second).matches("L-\\d+").isNotEqualTo(first);
  }

  @Test
  @DisplayName("F-01/BR-10: deactivate and reactivate; repeating it changes nothing")
  void deactivate() {
    long id = properties.create(minimal("PM-1"));

    properties.setActive(id, false, version(id));
    entityManager.flush();
    assertThat(properties.findActive()).extracting(PropertySummary::id).doesNotContain(id);
    assertThat(properties.findById(id).orElseThrow().active()).isFalse();

    long version = version(id);
    properties.setActive(id, false, version);
    entityManager.flush();
    assertThat(version(id)).isEqualTo(version);

    properties.setActive(id, true, version);
    entityManager.flush();
    assertThat(properties.findActive()).extracting(PropertySummary::id).contains(id);
    assertThat(events.stream(PropertyChangedEvent.class)).hasSize(3);
  }

  @Test
  @DisplayName("BR-10: a property without dependent data can be deleted")
  void delete() {
    long id = properties.create(minimal("PM-1"));

    properties.delete(id, version(id));

    assertThat(properties.findById(id)).isEmpty();
    assertThat(events.stream(PropertyChangedEvent.class)).hasSize(2);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "INSERT INTO rental_unit (property_id, code, unit_type) VALUES (?, 'G1', 'GARAGE')",
        "INSERT INTO settlement_period (property_id, year, period_start, period_end)"
            + " VALUES (?, 2025, DATE '2025-01-01', DATE '2025-12-31')"
      })
  @DisplayName("BR-10: with dependent data, deleting is rejected with the alternative")
  void deleteWithDependentData(String insert) {
    long id = properties.create(minimal("PM-1"));
    long version = version(id);
    jdbc.update(insert, id);

    assertThatThrownBy(() -> properties.delete(id, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("kann nicht gelöscht werden")
        .hasMessageContaining("deaktivieren Sie sie stattdessen");
    assertThat(events.stream(PropertyChangedEvent.class)).as("only the creation").hasSize(1);
  }

  @Test
  @DisplayName("F-85: a stale version is rejected for every change")
  void staleVersion() {
    long id = properties.create(minimal("PM-1"));
    long stale = version(id);
    properties.update(id, minimal("PM-2"), stale);

    assertThatThrownBy(() -> properties.update(id, minimal("PM-3"), stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> properties.setActive(id, false, stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> properties.delete(id, stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(properties.findDetails(id).orElseThrow().data().code()).isEqualTo("PM-2");
  }

  @Test
  @DisplayName("F-01: changing an unknown property is rejected with a German message")
  void unknownProperty() {
    assertThatThrownBy(() -> properties.update(-1, minimal("PM-1"), 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Liegenschaft wurde nicht gefunden.");
    assertThat(properties.findDetails(-1)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: MANAGEMENT reads with a masked IBAN and can't write")
  void management() {
    long id = insertWithIban();

    assertThat(properties.findDetails(id).orElseThrow().data().bankAccountIban())
        .isEqualTo("DE** … 3000");
    assertThatThrownBy(() -> properties.create(minimal("PM-1")))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> properties.update(id, minimal("PM-1"), 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> properties.setActive(id, false, 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> properties.delete(id, 0)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithAnonymousUser
  @DisplayName("3.3.1: without a permitted role the IBAN is masked")
  void anonymousIbanMasked() {
    assertThat(properties.findDetails(insertWithIban()).orElseThrow().data().bankAccountIban())
        .isEqualTo("DE** … 3000");
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("3.3.1: ADMIN writes and sees the IBAN in clear text")
  void admin() {
    long id = properties.create(full("PM-1"));

    assertThat(properties.findDetails(id).orElseThrow().data().bankAccountIban()).isEqualTo(IBAN);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("F-81/3.6: changes are audited with user and code, the IBAN is stored encrypted")
  void auditedAndEncrypted() {
    long id = properties.create(full("PM-AUDIT"));
    try {
      properties.setActive(id, false, version(id));

      Map<String, Object> row = jdbc.queryForMap("SELECT * FROM property WHERE id = ?", id);
      assertThat(row.get("created_by")).isEqualTo("clerk");
      assertThat(row.get("modified_by")).isEqualTo("clerk");
      assertThat((String) row.get("bank_account_iban")).isNotBlank().doesNotContain("3704", IBAN);
      assertThat(
              jdbc.queryForList(
                  "SELECT code || ' ' || active FROM property_aud WHERE id = ? ORDER BY rev",
                  String.class,
                  id))
          .containsExactly("PM-AUDIT true", "PM-AUDIT false");
      assertThat(
              jdbc.queryForList(
                  "SELECT bank_account_iban FROM property_aud WHERE id = ?", String.class, id))
          .allSatisfy(iban -> assertThat(iban).doesNotContain(IBAN));
    } finally {
      jdbc.update("DELETE FROM property_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM property WHERE id = ?", id);
    }
  }

  private long version(long id) {
    return properties.findDetails(id).orElseThrow().version();
  }

  /** Inserts a property with an encrypted IBAN without needing write permission. */
  private long insertWithIban() {
    String encrypted = new IbanEncryptionConverter(KEY).convertToDatabaseColumn(IBAN);
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city, bank_account_iban)"
            + " VALUES ('Haus', 'Teststraße', '1', '42651', 'Solingen', ?) RETURNING id",
        Long.class,
        encrypted);
  }

  private static PropertyData full(String code) {
    return new PropertyData(
        code,
        "Fachinformatikerstraße 31",
        "Fachinformatikerstraße",
        "31",
        "42651",
        "Solingen",
        "Vermieter GmbH",
        "Hausverwaltung, Teststraße 1, 42651 Solingen",
        "S. Muster",
        IBAN,
        "COBADEFFXXX",
        "Testbank",
        "Zentralheizung",
        "Holzpellets",
        new BigDecimal("60.5"),
        BaseCostAllocationKey.NHN);
  }

  private static PropertyData minimal(String code) {
    return new PropertyData(
        code,
        "Haus",
        "Teststraße",
        "1",
        "42651",
        "Solingen",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }
}
