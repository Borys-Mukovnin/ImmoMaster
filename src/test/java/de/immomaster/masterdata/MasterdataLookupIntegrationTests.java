package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * #25: the lookup API used by lease (F-10, F-03, F-16) reads the baseline masterdata tables. Test
 * data is inserted with SQL; each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class MasterdataLookupIntegrationTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired PropertyService propertyService;
  @Autowired RentalUnitService rentalUnitService;
  @Autowired PersonService personService;

  private long solingen;
  private long wuppertal;
  private long egL;
  private long og1R;
  private long garage;

  @BeforeEach
  void setUp() {
    solingen = insertProperty("Fachinformatikerstraße 31", true);
    wuppertal = insertProperty("Altbau Wuppertal", false);
    og1R = insertUnit(solingen, "OG1_R", "APARTMENT", "79.00", null, null);
    egL = insertUnit(solingen, "EG_L", "APARTMENT", "58.00", "2020-01-01", null);
    garage = insertUnit(wuppertal, "G1", "GARAGE", null, null, "2026-12-31");
    insertBlock(egL, "2026-06-01", "2026-06-30", "Renovierung");
    insertBlock(egL, "2026-01-01", "2026-01-15", "Rohrbruch");
  }

  @Test
  @DisplayName("F-10: properties by ID, all ordered by name, active only for new leases")
  void findsProperties() {
    PropertySummary found = propertyService.findById(solingen).orElseThrow();
    assertThat(found.name()).isEqualTo("Fachinformatikerstraße 31");
    assertThat(found.address().lines()).containsExactly("Teststraße 1", "42651 Solingen");
    assertThat(found.active()).isTrue();
    assertThat(propertyService.findById(wuppertal).orElseThrow().active()).isFalse();
    assertThat(propertyService.findById(-1)).isEmpty();

    assertThat(propertyService.findAll())
        .extracting(PropertySummary::id)
        .containsSubsequence(wuppertal, solingen);
    assertThat(propertyService.findActive())
        .extracting(PropertySummary::id)
        .contains(solingen)
        .doesNotContain(wuppertal);
  }

  @Test
  @DisplayName("F-03: units of a property ordered by code, with their blocks ordered by start")
  void findsUnitsOfPropertyWithBlocks() {
    List<RentalUnitSummary> units = rentalUnitService.findByProperty(solingen);

    assertThat(units).extracting(RentalUnitSummary::code).containsExactly("EG_L", "OG1_R");
    RentalUnitSummary first = units.getFirst();
    assertThat(first.propertyId()).isEqualTo(solingen);
    assertThat(first.unitType()).isEqualTo(UnitType.APARTMENT);
    assertThat(first.livingArea()).isEqualByComparingTo(new BigDecimal("58.00"));
    assertThat(first.rentableFrom()).isEqualTo(LocalDate.of(2020, 1, 1));
    assertThat(first.blocks())
        .extracting(UnitBlockSummary::reason)
        .containsExactly("Rohrbruch", "Renovierung");
    assertThat(first.isBlockedOn(LocalDate.of(2026, 6, 15))).isTrue();
    assertThat(units.get(1).blocks()).isEmpty();

    assertThat(rentalUnitService.findByProperty(-1)).isEmpty();
  }

  @Test
  @DisplayName("BR-02: unit lookup by ID returns the property, so lease can check one property")
  void findsUnitsByIdsAcrossProperties() {
    RentalUnitSummary single = rentalUnitService.findById(garage).orElseThrow();
    assertThat(single.propertyId()).isEqualTo(wuppertal);
    assertThat(single.livingArea()).isNull();
    assertThat(single.rentableUntil()).isEqualTo(LocalDate.of(2026, 12, 31));
    assertThat(rentalUnitService.findById(-1)).isEmpty();

    List<RentalUnitSummary> mixed = rentalUnitService.findByIds(List.of(garage, egL, og1R, -1L));
    assertThat(mixed).extracting(RentalUnitSummary::id).containsExactly(egL, og1R, garage);
    assertThat(mixed.stream().map(RentalUnitSummary::propertyId).distinct()).hasSize(2);
    assertThat(mixed.getFirst().blocks()).hasSize(2);

    assertThat(rentalUnitService.findByIds(List.of())).isEmpty();
  }

  @Test
  @DisplayName("F-04: person summary with name line and address block (T-19 names)")
  void findsPersonWithAddressBlock() {
    long cecile =
        insertPerson("Frau", null, "Cécile", "Mieter14a", "Musterweg", "3", "42651", "Solingen");
    long damiano =
        insertPerson("Herr", null, "Damiano", "Mieter14b", "Musterweg", "3", "42651", "Solingen");
    long doctor = insertPerson("Herr", "Dr.", "Max", "Mustermann", null, null, null, null);
    long minimal = insertPerson(null, null, null, "Mieter15", null, null, null, null);

    PersonSummary found = personService.findById(cecile).orElseThrow();
    assertThat(found.displayName()).isEqualTo("Cécile Mieter14a");
    assertThat(found.nameLine()).isEqualTo("Frau Cécile Mieter14a");
    assertThat(found.address().lines()).containsExactly("Musterweg 3", "42651 Solingen");
    assertThat(found.addressBlock())
        .containsExactly("Frau Cécile Mieter14a", "Musterweg 3", "42651 Solingen");
    assertThat(found.anonymized()).isFalse();

    // T-19: a letter to both parties joins their name lines.
    assertThat(
            personService.findByIds(List.of(cecile, damiano)).stream()
                .map(PersonSummary::nameLine)
                .toList())
        .containsExactly("Frau Cécile Mieter14a", "Herr Damiano Mieter14b");

    PersonSummary withTitle = personService.findById(doctor).orElseThrow();
    assertThat(withTitle.displayName()).isEqualTo("Dr. Max Mustermann");
    assertThat(withTitle.nameLine()).isEqualTo("Herr Dr. Max Mustermann");

    assertThat(personService.findById(minimal).orElseThrow().addressBlock())
        .containsExactly("Mieter15");
    assertThat(personService.findById(-1)).isEmpty();
    assertThat(personService.findByIds(List.of(minimal, cecile, -1L)))
        .extracting(PersonSummary::id)
        .containsExactly(cecile, minimal);
  }

  @Test
  @DisplayName("F-10: person search for party selection, case-insensitive, without anonymized")
  void searchesPersonsByName() {
    long cecile = insertPerson("Frau", null, "Cécile", "Mieter14a", null, null, null, null);
    long damiano = insertPerson("Herr", null, "Damiano", "Mieter14b", null, null, null, null);
    long gone = insertPerson(null, null, "Anna", "Mieter14c", null, null, null, null);
    jdbc.update("UPDATE person SET anonymized_on = DATE '2026-01-01' WHERE id = ?", gone);

    assertThat(personService.search("MIETER14", 10))
        .extracting(PersonSummary::id)
        .containsExactly(cecile, damiano);
    assertThat(personService.search("cécile mieter", 10))
        .extracting(PersonSummary::id)
        .containsExactly(cecile);
    assertThat(personService.search("damiano", 10))
        .extracting(PersonSummary::id)
        .containsExactly(damiano);
    assertThat(personService.search("Mieter14a CÉCILE", 10))
        .extracting(PersonSummary::id)
        .containsExactly(cecile);
    assertThat(personService.search("mieter14", 1)).hasSize(1);
    assertThat(personService.findById(gone).orElseThrow().anonymized()).isTrue();
  }

  @Test
  @DisplayName("F-10: person search treats % and _ literally and ignores blank queries")
  void searchEscapesWildcards() {
    insertPerson(null, null, "Max", "Mustermann", null, null, null, null);

    assertThat(personService.search("%", 10)).isEmpty();
    assertThat(personService.search("Must_rmann", 10)).isEmpty();
    assertThat(personService.search("  ", 10)).isEmpty();
    assertThat(personService.search(null, 10)).isEmpty();
    assertThat(personService.search("mustermann", 0)).isEmpty();
  }

  private long insertProperty(String name, boolean active) {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city, active)"
            + " VALUES (?, 'Teststraße', '1', '42651', 'Solingen', ?) RETURNING id",
        Long.class,
        name,
        active);
  }

  private long insertUnit(
      long propertyId,
      String code,
      String type,
      String livingArea,
      String rentableFrom,
      String rentableUntil) {
    return jdbc.queryForObject(
        "INSERT INTO rental_unit (property_id, code, unit_type, living_area, rentable_from,"
            + " rentable_until) VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS DATE),"
            + " CAST(? AS DATE)) RETURNING id",
        Long.class,
        propertyId,
        code,
        type,
        livingArea,
        rentableFrom,
        rentableUntil);
  }

  private void insertBlock(long unitId, String from, String to, String reason) {
    jdbc.update(
        "INSERT INTO unit_block (rental_unit_id, valid_from, valid_to, reason)"
            + " VALUES (?, CAST(? AS DATE), CAST(? AS DATE), ?)",
        unitId,
        from,
        to,
        reason);
  }

  private long insertPerson(
      String salutation,
      String title,
      String firstName,
      String lastName,
      String street,
      String houseNumber,
      String postalCode,
      String city) {
    return jdbc.queryForObject(
        "INSERT INTO person (salutation, title, first_name, last_name, street, house_number,"
            + " postal_code, city) VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
        Long.class,
        salutation,
        title,
        firstName,
        lastName,
        street,
        houseNumber,
        postalCode,
        city);
  }
}
