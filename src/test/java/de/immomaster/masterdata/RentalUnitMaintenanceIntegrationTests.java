package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** #136: maintain rental units and their blocks. Rolled back, except the audit test. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@RecordApplicationEvents
@Transactional
@WithMockUser(username = "clerk", roles = "CLERK")
class RentalUnitMaintenanceIntegrationTests {

  private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);
  private static final LocalDate MAR_31 = LocalDate.of(2026, 3, 31);

  @Autowired RentalUnitService units;
  @Autowired JdbcTemplate jdbc;
  @Autowired EntityManager entityManager;
  @Autowired ApplicationEvents events;

  private long propertyId;

  @BeforeEach
  void property() {
    propertyId = insertProperty();
  }

  @Test
  @DisplayName("F-02: a new unit keeps all its fields and is announced")
  void create() {
    long id = units.create(propertyId, full("EG_L"));
    entityManager.clear();

    RentalUnitDetails details = units.findDetails(id).orElseThrow();
    assertThat(details.propertyId()).isEqualTo(propertyId);
    assertThat(details.data())
        .usingRecursiveComparison()
        .withComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .isEqualTo(full("EG_L"));
    assertThat(details.blocks()).isEmpty();
    assertThat(units.findByProperty(propertyId)).extracting(RentalUnitSummary::id).contains(id);
    assertThat(events.stream(RentalUnitChangedEvent.class))
        .containsExactly(new RentalUnitChangedEvent(id, propertyId));
  }

  @Test
  @DisplayName("F-02: all fields can be changed; saving without changes keeps the version")
  void update() {
    long id = units.create(propertyId, full("EG_L"));
    RentalUnitData garage = garage("G1");

    units.update(id, garage, version(id));
    entityManager.clear();

    RentalUnitDetails changed = units.findDetails(id).orElseThrow();
    assertThat(changed.data()).isEqualTo(garage);
    assertThat(events.stream(RentalUnitChangedEvent.class)).hasSize(2);

    units.update(id, full("EG_L"), changed.version());
    entityManager.clear();
    RentalUnitDetails before = units.findDetails(id).orElseThrow();
    units.update(id, before.data(), before.version());
    assertThat(version(id)).isEqualTo(before.version());
  }

  @Test
  @DisplayName("BR-01: the service rejects invalid fields, whoever calls it")
  void rejectsInvalidFields() {
    long id = units.create(propertyId, full("EG_L"));
    long version = version(id);
    RentalUnitData noArea =
        new RentalUnitData("EG_R", UnitType.APARTMENT, null, null, null, null, null);

    assertThatThrownBy(() -> units.create(propertyId, noArea))
        .isInstanceOf(ConstraintViolationException.class)
        .hasMessageContaining("Bei Wohnungen ist die Wohnfläche Pflicht.");
    assertThatThrownBy(() -> units.update(id, noArea, version))
        .isInstanceOf(ConstraintViolationException.class);
    assertThatThrownBy(() -> units.addBlock(id, new UnitBlockData(MAR_31, JAN_1, "Renovierung")))
        .isInstanceOf(ConstraintViolationException.class)
        .hasMessageContaining("Das Ende der Sperre darf nicht vor dem Beginn liegen.");
  }

  @Test
  @DisplayName("BR-01: the code is unique per property ignoring case, not across properties")
  void uniqueCode() {
    long first = units.create(propertyId, garage("G1"));
    long second = units.create(propertyId, garage("G2"));

    assertThatThrownBy(() -> units.create(propertyId, garage("g1")))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Das Kürzel „g1“ ist in dieser Liegenschaft schon vergeben.");
    assertThatThrownBy(() -> units.update(second, garage("G1"), version(second)))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("schon vergeben");
    units.update(first, garage("g1"), version(first)); // its own code in another case

    long other = insertProperty();
    assertThat(units.create(other, garage("G1"))).isPositive();

    assertThat(units.findByCode(propertyId, " G1 ").orElseThrow().id()).isEqualTo(first);
    assertThat(units.findByCode(propertyId, "G9")).isEmpty();
    assertThat(units.findByCode(propertyId, " ")).isEmpty();
    assertThat(units.findByCode(propertyId, null)).isEmpty();
  }

  @Test
  @DisplayName("BR-01: the database also rejects a code that differs only in case")
  void uniqueCodeInDatabase() {
    units.create(propertyId, garage("G1"));

    assertThatThrownBy(() ->
            jdbc.update(
                "INSERT INTO rental_unit (property_id, code, unit_type)"
                    + " VALUES (?, 'g1', 'GARAGE')",
                propertyId))
        .isInstanceOf(DuplicateKeyException.class)
        .hasMessageContaining("uq_rental_unit_property_code");
  }

  @Test
  @DisplayName("E-16: two flats stay two units, so no living area is counted twice")
  void noMergedUnits(@Autowired PropertyService properties) {
    units.create(propertyId, full("EG_L"));
    units.create(propertyId, full("EG_R"));

    assertThat(properties.totalLivingArea(propertyId)).isEqualByComparingTo("145");
  }

  @Test
  @DisplayName("F-02: blocks can be added, changed and removed; each change is announced")
  void blocks() {
    long id = units.create(propertyId, full("EG_L"));

    long open = units.addBlock(id, new UnitBlockData(MAR_31, null, "Wasserschaden"));
    long renovation = units.addBlock(id, new UnitBlockData(JAN_1, JAN_1, "Renovierung"));
    entityManager.clear();
    assertThat(units.findDetails(id).orElseThrow().blocks())
        .extracting(UnitBlockDetails::id)
        .as("ordered by start date")
        .containsExactly(renovation, open);
    assertThat(units.findById(id).orElseThrow().isBlockedOn(JAN_1.plusDays(1))).isFalse();

    units.updateBlock(renovation, new UnitBlockData(JAN_1, MAR_31, "Sanierung"), 0);
    entityManager.clear();
    assertThat(units.findById(id).orElseThrow().isBlockedOn(JAN_1.plusDays(1))).isTrue();
    assertThat(units.findDetails(id).orElseThrow().blocks().getFirst().data())
        .isEqualTo(new UnitBlockData(JAN_1, MAR_31, "Sanierung"));

    units.removeBlock(open, 0);
    assertThat(units.findDetails(id).orElseThrow().blocks())
        .extracting(UnitBlockDetails::id)
        .containsExactly(renovation);
    assertThat(events.stream(RentalUnitChangedEvent.class))
        .hasSize(5)
        .containsOnly(new RentalUnitChangedEvent(id, propertyId));
  }

  @Test
  @DisplayName("BR-10: a unit without dependent data is deleted together with its blocks")
  void delete() {
    long id = units.create(propertyId, full("EG_L"));
    units.addBlock(id, new UnitBlockData(JAN_1, null, "Renovierung"));

    units.delete(id, version(id));

    assertThat(units.findById(id)).isEmpty();
    assertThat(count("SELECT count(*) FROM unit_block WHERE rental_unit_id = ?", id)).isZero();
    assertThat(events.stream(RentalUnitChangedEvent.class)).hasSize(3);
  }

  @Test
  @DisplayName("BR-10: a unit with a lease can't be deleted, the message names the alternative")
  void deleteWithLease() {
    long id = units.create(propertyId, full("EG_L"));
    long version = version(id);
    long leaseId =
        jdbc.queryForObject(
            "INSERT INTO lease (lease_number, lease_type, start_date)"
                + " VALUES ('T-136', 'RESIDENTIAL', DATE '2026-01-01') RETURNING id",
            Long.class);
    jdbc.update(
        "INSERT INTO lease_unit (lease_id, rental_unit_id, share, valid_from)"
            + " VALUES (?, ?, 1, DATE '2026-01-01')",
        leaseId,
        id);

    assertDeleteRejected(id, version);
  }

  @Test
  @DisplayName("BR-10: a unit with consumption values can't be deleted")
  void deleteWithConsumptionValue() {
    long id = units.create(propertyId, full("EG_L"));
    long version = version(id);
    jdbc.update(
        "INSERT INTO consumption_reading"
            + " (property_id, year, allocation_key_id, rental_unit_id, reading_value)"
            + " VALUES (?, 2025, (SELECT min(id) FROM allocation_key), ?, 10)",
        propertyId,
        id);

    assertDeleteRejected(id, version);
  }

  @Test
  @DisplayName("F-85: a stale version is rejected for every change of a unit or block")
  void staleVersion() {
    long id = units.create(propertyId, garage("G1"));
    long block = units.addBlock(id, new UnitBlockData(JAN_1, null, "Renovierung"));
    long stale = version(id);
    units.update(id, garage("G2"), stale);
    UnitBlockData changed = new UnitBlockData(JAN_1, MAR_31, "Renovierung");
    units.updateBlock(block, changed, 0);

    assertThatThrownBy(() -> units.update(id, garage("G3"), stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> units.delete(id, stale))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> units.updateBlock(block, changed, 0))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThatThrownBy(() -> units.removeBlock(block, 0))
        .isInstanceOf(OptimisticLockingFailureException.class);
    assertThat(units.findDetails(id).orElseThrow().data().code()).isEqualTo("G2");
  }

  @Test
  @DisplayName("F-02: unknown properties, units and blocks are rejected with a German message")
  void unknownIds() {
    UnitBlockData block = new UnitBlockData(JAN_1, null, "Renovierung");

    assertThatThrownBy(() -> units.create(-1, garage("G1")))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Liegenschaft wurde nicht gefunden.");
    assertThatThrownBy(() -> units.update(-1, garage("G1"), 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Mieteinheit wurde nicht gefunden.");
    assertThatThrownBy(() -> units.delete(-1, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Mieteinheit wurde nicht gefunden.");
    assertThatThrownBy(() -> units.removeBlock(-1, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Sperre wurde nicht gefunden.");
    assertThatThrownBy(() -> units.addBlock(-1, block))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Mieteinheit wurde nicht gefunden.");
    assertThatThrownBy(() -> units.updateBlock(-1, block, 0))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Die Sperre wurde nicht gefunden.");
    assertThat(units.findDetails(-1)).isEmpty();
  }

  @Test
  @WithMockUser(roles = "MANAGEMENT")
  @DisplayName("3.3.1: MANAGEMENT reads units but can't write")
  void management() {
    long id =
        jdbc.queryForObject(
            "INSERT INTO rental_unit (property_id, code, unit_type)"
                + " VALUES (?, 'G1', 'GARAGE') RETURNING id",
            Long.class,
            propertyId);
    UnitBlockData block = new UnitBlockData(JAN_1, null, "Renovierung");

    assertThat(units.findDetails(id).orElseThrow().data().code()).isEqualTo("G1");
    assertThatThrownBy(() -> units.create(propertyId, garage("G2")))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> units.update(id, garage("G2"), 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> units.delete(id, 0)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> units.addBlock(id, block)).isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> units.updateBlock(1, block, 0))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> units.removeBlock(1, 0)).isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @WithMockUser(username = "admin", roles = "ADMIN")
  @DisplayName("3.3.1: ADMIN writes units and blocks")
  void admin() {
    long id = units.create(propertyId, garage("G1"));
    units.removeBlock(units.addBlock(id, new UnitBlockData(JAN_1, null, "Renovierung")), 0);
    units.delete(id, version(id));

    assertThat(units.findById(id)).isEmpty();
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("F-81: changes and deletions of units and blocks are audited with the user")
  void audited() {
    long id = units.create(propertyId, full("AUDIT"));
    long block = units.addBlock(id, new UnitBlockData(JAN_1, null, "Renovierung"));
    try {
      units.update(id, garage("AUDIT-2"), version(id));

      Map<String, Object> row = jdbc.queryForMap("SELECT * FROM rental_unit WHERE id = ?", id);
      assertThat(row.get("created_by")).isEqualTo("clerk");
      assertThat(row.get("modified_by")).isEqualTo("clerk");

      units.delete(id, version(id));
      assertThat(
              jdbc.queryForList(
                  "SELECT code FROM rental_unit_aud WHERE id = ? AND revtype < 2 ORDER BY rev",
                  String.class,
                  id))
          .containsExactly("AUDIT", "AUDIT-2");
      assertThat(count("SELECT count(*) FROM rental_unit_aud WHERE id = ? AND revtype = 2", id))
          .isEqualTo(1);
      assertThat(count("SELECT count(*) FROM unit_block_aud WHERE id = ? AND revtype = 2", block))
          .isEqualTo(1);
    } finally {
      jdbc.update("DELETE FROM unit_block_aud WHERE id = ?", block);
      jdbc.update("DELETE FROM rental_unit_aud WHERE id = ?", id);
      jdbc.update("DELETE FROM unit_block WHERE rental_unit_id = ?", id);
      jdbc.update("DELETE FROM rental_unit WHERE id = ?", id);
      jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
    }
  }

  private void assertDeleteRejected(long id, long version) {
    assertThatThrownBy(() -> units.delete(id, version))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("kann nicht gelöscht werden")
        .hasMessageContaining("„vermietbar bis“");
    assertThat(events.stream(RentalUnitChangedEvent.class)).as("only the creation").hasSize(1);
  }

  private long version(long id) {
    return units.findDetails(id).orElseThrow().version();
  }

  private long count(String sql, long id) {
    return jdbc.queryForObject(sql, Long.class, id);
  }

  private long insertProperty() {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES ('Haus', 'Teststraße', '1', '42651', 'Solingen') RETURNING id",
        Long.class);
  }

  private static RentalUnitData full(String code) {
    return new RentalUnitData(
        code,
        UnitType.APARTMENT,
        "EG links",
        new BigDecimal("72.5"),
        "Strom 4711, Wasser 0815",
        JAN_1,
        LocalDate.of(2030, 12, 31));
  }

  private static RentalUnitData garage(String code) {
    return new RentalUnitData(code, UnitType.GARAGE, null, null, null, null, null);
  }
}
