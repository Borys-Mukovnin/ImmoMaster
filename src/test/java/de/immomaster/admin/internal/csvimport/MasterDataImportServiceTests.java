package de.immomaster.admin.internal.csvimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitType;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.annotation.Transactional;

/** CSV import of master data (F-83, S-04, T-27) with synthetic files; each test is rolled back. */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + MasterDataImportServiceTests.KEY)
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(roles = "ADMIN")
class MasterDataImportServiceTests {

  /** Test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String PROPERTIES_HEADER =
      "liegenschaft_kuerzel;bezeichnung;strasse;plz;ort;iban_mietkonto;bic;unterzeichner;brennstoff;"
          + "anteil_verbrauch_heizung\n";
  private static final String UNITS_HEADER =
      "liegenschaft_kuerzel;einheit_kuerzel;typ;lage;wohnflaeche_qm;vermietbar_ab\n";
  private static final String PERSONS_HEADER =
      "personennr;anrede;vorname;nachname;geburtsdatum;telefon;mobil;email;strasse;plz;ort;iban;bic;"
          + "lastschrift\n";
  private static final String IBAN = "DE89 3704 0044 0532 0130 00";

  @Autowired MasterDataImportService service;
  @Autowired PropertyService properties;
  @Autowired RentalUnitService rentalUnits;
  @Autowired PersonService persons;
  @Autowired EntityManager em;

  private static byte[] csv(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  private static List<String> texts(ImportReport report) {
    return report.errors().stream().map(ImportError::text).toList();
  }

  /** The cause of an error whose text comes from masterdata's validator. */
  private static String cause(ImportReport report, String file, int row, String column) {
    return report.errors().stream()
        .filter(e -> e.file().equals(file) && e.row() == row && column.equals(e.column()))
        .findFirst()
        .orElseThrow()
        .cause();
  }

  private static ImportFiles validFiles() {
    byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    byte[] propertyCsv =
        csv(
            PROPERTIES_HEADER
                + "IMP-1;\"Haus am Markt; Nord\";Am Markt 12-14;42651;Solingen;"
                + IBAN
                + ";COBADEFFXXX;Erika Muster;Gas;65,5 %\n");
    byte[] withBom = new byte[bom.length + propertyCsv.length];
    System.arraycopy(bom, 0, withBom, 0, bom.length);
    System.arraycopy(propertyCsv, 0, withBom, bom.length, propertyCsv.length);
    return new ImportFiles(
        withBom,
        csv(
            UNITS_HEADER
                + "imp-1;W1;Wohnung;EG links;58,5;01.02.2026\n"
                + "\n"
                + "IMP-1;G1;GARAGE;Hof;;\n"),
        csv(
            PERSONS_HEADER
                + "P-IMP-1;frau;Erika;Muster;24.12.1980;0212 123;;erika@example.org;Hauptstraße 5a;"
                + "42651;Solingen;"
                + IBAN
                + ";;J\n"
                + "P-IMP-2;Herr;Max;Test;;;;;Postfach;;;;;\n"));
  }

  @Test
  @DisplayName(
      "T-27: missing living area in row 5 of einheiten.csv is reported, nothing is imported")
  void t27() {
    ImportFiles files =
        new ImportFiles(
            csv(PROPERTIES_HEADER + "IMP-27;Haus 27;Teststraße 27;42651;Solingen;;;;;\n"),
            csv(
                UNITS_HEADER
                    + "IMP-27;W1;WOHNUNG;EG;50;\n"
                    + "IMP-27;W2;WOHNUNG;OG;60;\n"
                    + "IMP-27;G1;GARAGE;Hof;;\n"
                    + "IMP-27;W3;WOHNUNG;DG;;\n"),
            null);

    ImportReport report = service.importFiles(files);

    assertThat(texts(report))
        .containsExactly("einheiten.csv, Zeile 5, wohnflaeche_qm: Pflichtfeld bei WOHNUNG");
    assertThat(report.imported()).isFalse();
    assertThat(properties.findByCode("IMP-27")).isEmpty();
  }

  @Test
  @DisplayName("F-83: an error-free upload is imported with business keys in one go")
  void importValidFiles() {
    ImportReport report = service.importFiles(validFiles());

    assertThat(report.errors()).isEmpty();
    assertThat(report.imported()).isTrue();
    assertThat(report)
        .extracting(ImportReport::properties, ImportReport::rentalUnits, ImportReport::persons)
        .containsExactly(1, 2, 2);
    assertThat(report.created()).isEqualTo(5);

    PropertySummary property = properties.findByCode("imp-1").orElseThrow();
    PropertyData data = properties.findDetails(property.id()).orElseThrow().data();
    assertThat(data.name()).isEqualTo("Haus am Markt; Nord");
    assertThat(data.street()).isEqualTo("Am Markt");
    assertThat(data.houseNumber()).isEqualTo("12-14");
    assertThat(data.heatingConsumptionShare()).isEqualByComparingTo("65.5");
    assertThat(data.bankAccountIban()).isEqualTo("DE89370400440532013000");

    assertThat(rentalUnits.findByProperty(property.id()))
        .extracting(
            RentalUnitSummary::code,
            RentalUnitSummary::unitType,
            u ->
                u.livingArea() == null ? null : u.livingArea().stripTrailingZeros().toPlainString(),
            RentalUnitSummary::rentableFrom)
        .containsExactly(
            tuple("G1", UnitType.GARAGE, null, null),
            tuple("W1", UnitType.APARTMENT, "58.5", LocalDate.of(2026, 2, 1)));

    PersonData erika =
        persons
            .findDetails(persons.findByPersonNumber("P-IMP-1").orElseThrow().id())
            .orElseThrow()
            .data();
    assertThat(erika.salutation()).isEqualTo("Frau");
    assertThat(erika.birthDate()).isEqualTo(LocalDate.of(1980, 12, 24));
    assertThat(erika.street()).isEqualTo("Hauptstraße");
    assertThat(erika.houseNumber()).isEqualTo("5a");
    assertThat(erika.directDebitMandate()).isTrue();
    PersonData max =
        persons
            .findDetails(persons.findByPersonNumber("P-IMP-2").orElseThrow().id())
            .orElseThrow()
            .data();
    assertThat(max.street()).isEqualTo("Postfach");
    assertThat(max.houseNumber()).isNull();
    assertThat(max.directDebitMandate()).isFalse();
  }

  @Test
  @DisplayName("F-83: the dry run checks everything and writes nothing")
  void dryRunWritesNothing() {
    ImportReport report = service.dryRun(validFiles());

    assertThat(report.valid()).isTrue();
    assertThat(report.imported()).isFalse();
    assertThat(properties.findByCode("IMP-1")).isEmpty();
    assertThat(persons.findByPersonNumber("P-IMP-1")).isEmpty();
  }

  @Test
  @DisplayName(
      "F-83, BR-01, BR-06, BR-07: all errors of all files are collected, ordered by file, row and"
          + " column")
  void collectsAllErrors() {
    ImportFiles files =
        new ImportFiles(
            csv(
                PROPERTIES_HEADER
                    + "IMP-A;Haus A;Teststraße;42651;Solingen;DE00 1234;;;;80\n"
                    + "imp-a;Haus A2;Teststraße 2;42651;Solingen;;;;;\n"),
            csv(
                UNITS_HEADER
                    + "IMP-A;W1;WOHNUNG;EG;58.5;\n"
                    + "IMP-A;W3;WOHNUNG;EG;0;31.02.2026\n"
                    + "IMP-X;S1;Dachboden;Dach;;\n"
                    + ";S2;GARAGE;Hof;;\n"
                    + "IMP-A;W9;WOHNUNG;;72.500;\n"
                    + "IMP-A;W1;GARAGE;;;\n"),
            csv(
                PERSONS_HEADER
                    + "P-A;Herr;Max;;;;;;;;;DE00 1;;X\n"
                    + "P-B;Frau;Eva;Muster;01.01.2099;;;;;;;;;\n"
                    + ";;;Ohne Nummer;;;;;;;;;;\n"
                    + "p-a;;;;;;;;;;;;;\n"));

    ImportReport report = service.dryRun(files);

    assertThat(texts(report))
        .containsExactly(
            "liegenschaften.csv, Zeile 2, strasse: Die Hausnummer fehlt: bitte als „Straße"
                + " Hausnummer“ angeben, z. B. „Hauptstraße 12a“.",
            "liegenschaften.csv, Zeile 2, iban_mietkonto: "
                + cause(report, "liegenschaften.csv", 2, "iban_mietkonto"),
            "liegenschaften.csv, Zeile 2, anteil_verbrauch_heizung: Der Verbrauchsanteil der"
                + " Heizkosten muss zwischen 50 und 70 % liegen.",
            "liegenschaften.csv, Zeile 3, liegenschaft_kuerzel: „imp-a“ kommt in Zeile 2 schon vor.",
            "einheiten.csv, Zeile 2, wohnflaeche_qm: Ungültige Zahl „58.5“: bitte mit Dezimalkomma"
                + " angeben, z. B. 58,5.",
            "einheiten.csv, Zeile 3, wohnflaeche_qm: Die Wohnfläche muss größer als 0 sein.",
            "einheiten.csv, Zeile 3, vermietbar_ab: Ungültiges Datum „31.02.2026“: bitte als"
                + " TT.MM.JJJJ angeben.",
            "einheiten.csv, Zeile 4, liegenschaft_kuerzel: Die Liegenschaft „IMP-X“ gibt es weder"
                + " in liegenschaften.csv noch im Bestand.",
            "einheiten.csv, Zeile 4, typ: Unbekannter Typ „Dachboden“: erlaubt sind WOHNUNG,"
                + " GARAGE, STELLPLATZ, SPEICHER, KELLER, SONSTIGES.",
            "einheiten.csv, Zeile 5, liegenschaft_kuerzel: Pflichtfeld",
            "einheiten.csv, Zeile 6, lage: Pflichtfeld",
            "einheiten.csv, Zeile 6, wohnflaeche_qm: Ungültige Zahl „72.500“: bitte mit"
                + " Dezimalkomma angeben, z. B. 58,5.",
            "einheiten.csv, Zeile 7, einheit_kuerzel: „W1“ kommt in Zeile 2 schon vor.",
            "personen.csv, Zeile 2, nachname: Pflichtfeld",
            "personen.csv, Zeile 2, iban: " + cause(report, "personen.csv", 2, "iban"),
            "personen.csv, Zeile 2, lastschrift: Ungültiger Wert „X“: bitte J oder N angeben.",
            "personen.csv, Zeile 3, geburtsdatum: Das Geburtsdatum darf nicht in der Zukunft"
                + " liegen.",
            "personen.csv, Zeile 4, personennr: Pflichtfeld",
            "personen.csv, Zeile 4, anrede: Pflichtfeld",
            "personen.csv, Zeile 4, vorname: Pflichtfeld",
            "personen.csv, Zeile 5, personennr: „p-a“ kommt in Zeile 2 schon vor.");
    assertThat(cause(report, "personen.csv", 2, "iban")).contains("IBAN");
    assertThat(report.rentalUnits()).isEqualTo(6);
  }

  @Test
  @DisplayName("F-83: missing and unknown columns and unreadable files are reported, no crash")
  void fileErrors() {
    byte[] latin1 =
        (PERSONS_HEADER + "P-1;Herr;Jörg;Müller;;;;;;;;;;\n").getBytes(StandardCharsets.ISO_8859_1);
    ImportFiles files =
        new ImportFiles(
            csv("liegenschaft_kuerzel;bezeichnung;strasse;plz;stadt\nIMP-H;Haus;Weg 1;1;X\n"),
            csv(UNITS_HEADER + "IMP-H;W1;WOHNUNG;EG;50\n"),
            latin1);

    ImportReport report = service.importFiles(files);

    assertThat(texts(report))
        .containsExactly(
            "liegenschaften.csv, Zeile 1, ort: Die Pflichtspalte fehlt.",
            "liegenschaften.csv, Zeile 1, stadt: Unbekannte Spalte.",
            "einheiten.csv, Zeile 2: Die Zeile hat 5 statt 6 Werte (Semikolon zu viel oder zu"
                + " wenig?).",
            "personen.csv: Die Datei ist nicht lesbar: sie ist nicht in UTF-8 gespeichert.");
    assertThat(report.imported()).isFalse();
  }

  @Test
  @DisplayName(
      "F-83: rows are file lines (multi-line values count), a trailing ';' is ignored, a missing"
          + " optional column is reported once")
  void fileFormatDetails() {
    ImportFiles files =
        new ImportFiles(
            csv(
                PROPERTIES_HEADER.replace("\n", ";\n")
                    + "IMP-M;\"Haus\nmit Umbruch\";Weg 1;42651;Solingen;;;;;;\n"
                    + "IMP-N;Haus N;Weg 2;;Solingen;;;;;;\n"),
            csv(
                "liegenschaft_kuerzel;einheit_kuerzel;typ;lage\n"
                    + "IMP-M;W1;WOHNUNG;EG\n"
                    + "IMP-M;W2;WOHNUNG;OG\n"),
            null);

    ImportReport report = service.dryRun(files);

    assertThat(texts(report))
        .containsExactly(
            "liegenschaften.csv, Zeile 4, plz: Pflichtfeld",
            "einheiten.csv, Zeile 1, wohnflaeche_qm: Die Spalte fehlt, wird aber gebraucht"
                + " (zuerst in Zeile 2).");
  }

  @Test
  @DisplayName(
      "F-83: an existing key updates the record; empty cells keep the stored values, unchanged"
          + " records are not written")
  void existingKeysUpdate() {
    service.importFiles(validFiles());
    em.flush();
    long maxId = persons.findByPersonNumber("P-IMP-2").orElseThrow().id();
    long maxVersion = persons.findDetails(maxId).orElseThrow().version();

    ImportFiles update =
        new ImportFiles(
            csv(PROPERTIES_HEADER + "imp-1;;;;;;;;;60\n"),
            csv(UNITS_HEADER + "IMP-1;W1;;;62;\n" + "IMP-1;W2;WOHNUNG;OG;40;\n"),
            csv(
                PERSONS_HEADER
                    + "P-IMP-1;;;;;;;neu@example.org;;;;;;\n"
                    + "P-IMP-2;Herr;Max;Test;;;;;Postfach;;;;;\n"));

    ImportReport dryRun = service.dryRun(update);
    assertThat(dryRun.errors()).isEmpty();
    assertThat(dryRun)
        .extracting(ImportReport::created, ImportReport::updated, ImportReport::unchanged)
        .containsExactly(1, 3, 1);

    ImportReport report = service.importFiles(update);
    assertThat(report.imported()).isTrue();
    em.flush();

    PropertySummary property = properties.findByCode("IMP-1").orElseThrow();
    PropertyData data = properties.findDetails(property.id()).orElseThrow().data();
    assertThat(data.heatingConsumptionShare()).isEqualByComparingTo("60");
    assertThat(data.name()).isEqualTo("Haus am Markt; Nord");
    assertThat(data.houseNumber()).isEqualTo("12-14");
    assertThat(data.bankAccountIban()).isEqualTo("DE89370400440532013000");

    assertThat(rentalUnits.findByProperty(property.id()))
        .extracting(
            RentalUnitSummary::code,
            RentalUnitSummary::unitType,
            RentalUnitSummary::location,
            u ->
                u.livingArea() == null ? null : u.livingArea().stripTrailingZeros().toPlainString())
        .containsExactly(
            tuple("G1", UnitType.GARAGE, "Hof", null),
            tuple("W1", UnitType.APARTMENT, "EG links", "62"),
            tuple("W2", UnitType.APARTMENT, "OG", "40"));

    PersonData erika =
        persons
            .findDetails(persons.findByPersonNumber("P-IMP-1").orElseThrow().id())
            .orElseThrow()
            .data();
    assertThat(erika.email()).isEqualTo("neu@example.org");
    assertThat(erika.firstName()).isEqualTo("Erika");
    assertThat(erika.houseNumber()).isEqualTo("5a");
    assertThat(erika.directDebitMandate()).isTrue();
    assertThat(persons.findDetails(maxId).orElseThrow().version()).isEqualTo(maxVersion);
  }

  @Test
  @DisplayName("F-83: an update is checked like a new record, e.g. BR-07 and the key in the file")
  void updateIsValidated() {
    service.importFiles(validFiles());

    ImportReport report =
        service.importFiles(
            new ImportFiles(
                csv(PROPERTIES_HEADER + "IMP-1;;;;;;;;;45\n" + "imp-1;;;;;;;;;55\n"), null, null));

    assertThat(texts(report))
        .containsExactly(
            "liegenschaften.csv, Zeile 2, anteil_verbrauch_heizung: Der Verbrauchsanteil der"
                + " Heizkosten muss zwischen 50 und 70 % liegen.",
            "liegenschaften.csv, Zeile 3, liegenschaft_kuerzel: „imp-1“ kommt in Zeile 2 schon"
                + " vor.");
    assertThat(
            properties
                .findDetails(properties.findByCode("IMP-1").orElseThrow().id())
                .orElseThrow()
                .data()
                .heatingConsumptionShare())
        .isEqualByComparingTo("65.5");
  }

  @Test
  @DisplayName("F-83: at least one file is needed")
  void noFile() {
    assertThatThrownBy(() -> service.dryRun(new ImportFiles(null, null, null)))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Bitte mindestens eine Datei auswählen.");
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-83: only ADMIN may import (3.3.1)")
  void adminOnly() {
    assertThatThrownBy(() -> service.dryRun(validFiles()))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.importFiles(validFiles()))
        .isInstanceOf(AccessDeniedException.class);
  }
}
