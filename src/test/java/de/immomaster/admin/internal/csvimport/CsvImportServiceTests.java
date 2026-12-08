package de.immomaster.admin.internal.csvimport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PropertyService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * CSV import of all files with leases and condition periods (F-83, UC-13, S-04), synthetic data.
 * Each test is rolled back; the dry run never writes anything because it rolls back its own
 * transaction.
 */
@SpringBootTest(properties = "immomaster.common.iban-encryption-key=" + CsvImportServiceTests.KEY)
@Import(TestcontainersConfiguration.class)
@Transactional
@RecordApplicationEvents
@WithMockUser(username = "admin1", roles = "ADMIN")
class CsvImportServiceTests {

  /** Test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  static final String PROPERTIES =
      "liegenschaft_kuerzel;bezeichnung;strasse;plz;ort\n"
          + "IMP-LW;Haus Lindenweg;Lindenweg 5;42651;Solingen\n";
  static final String UNITS =
      "liegenschaft_kuerzel;einheit_kuerzel;typ;lage;wohnflaeche_qm\n"
          + "IMP-LW;IMPW1;Wohnung;EG links;60,0\n"
          + "IMP-LW;IMPW2;Wohnung;OG;55,0\n"
          + "IMP-LW;IMPG1;Garage;Hof;\n";
  static final String PERSONS =
      "personennr;anrede;vorname;nachname\n"
          + "IMP-P1;Herr;Max;Lindmann\n"
          + "IMP-P2;Frau;Erika;Lindmann\n"
          + "IMP-P3;Herr;Paul;Garagner\n";
  static final String LEASE_HEADER =
      "vertragsnr;vertragsart;beginn;ende;kuendigungsfrist_monate;parteien;einheiten\n";
  static final String LEASES =
      LEASE_HEADER
          + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|IMP-P2;IMPW1:1\n"
          + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1\n";
  static final String CONDITION_HEADER =
      "vertragsnr;gueltig_ab;personen_haushalt;kaltmiete;zusatzmiete;vz_betriebskosten;"
          + "vz_heizkosten;vz_hausstrom_wasser\n";
  static final String CONDITIONS =
      CONDITION_HEADER
          + "IMP-V1;01.01.2025;2;670,00;;190,00;95,00;\n"
          + "IMP-V1;01.01.2024;2;650,00;;180,00;90,00;\n"
          + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00;10,00;;\n";

  @Autowired CsvImportService service;
  @Autowired PropertyService properties;
  @Autowired JdbcTemplate jdbc;
  @Autowired ApplicationEvents events;

  static byte[] csv(String text) {
    return text == null ? null : text.getBytes(StandardCharsets.UTF_8);
  }

  static UploadedFiles files(String leases, String conditions) {
    return new UploadedFiles(
        csv(PROPERTIES), csv(UNITS), csv(PERSONS), csv(leases), csv(conditions));
  }

  private static List<String> texts(CsvImportResult result) {
    return result.errors().stream().map(ImportError::text).toList();
  }

  private int leaseCount(String number) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM lease WHERE lease_number = ?", Integer.class, number);
  }

  @Test
  @DisplayName("F-83: the dry run checks all five files, counts their records and writes nothing")
  void dryRunWritesNothing() {
    CsvImportResult result = service.dryRun(files(LEASES, CONDITIONS));

    assertThat(texts(result)).isEmpty();
    assertThat(result.imported()).isFalse();
    assertThat(result.rows())
        .containsExactly(
            Map.entry("liegenschaften.csv", 1),
            Map.entry("einheiten.csv", 3),
            Map.entry("personen.csv", 3),
            Map.entry("vertraege.csv", 2),
            Map.entry("konditionen.csv", 3));
    assertThat(properties.findByCode("IMP-LW")).isEmpty();
    assertThat(leaseCount("IMP-V1")).isZero();
  }

  @Test
  @DisplayName("F-83: the import creates master data, leases with parties, units and history")
  void importsAllFiles() {
    CsvImportResult result = service.importFiles(files(LEASES, CONDITIONS), "admin1");

    assertThat(texts(result)).isEmpty();
    assertThat(result.imported()).isTrue();
    assertThat(leaseCount("IMP-V1")).isOne();
    assertThat(
            jdbc.queryForList(
                "SELECT p.person_number, lp.party_role FROM lease_party lp"
                    + " JOIN lease l ON l.id = lp.lease_id JOIN person p ON p.id = lp.person_id"
                    + " WHERE l.lease_number = 'IMP-V1' ORDER BY p.person_number"))
        .extracting(r -> r.get("person_number"), r -> r.get("party_role"))
        .containsExactly(tuple("IMP-P1", "MAIN_TENANT"), tuple("IMP-P2", "CO_TENANT"));
    assertThat(
            jdbc.queryForList(
                "SELECT cp.valid_from, cp.valid_to FROM condition_period cp"
                    + " JOIN lease l ON l.id = cp.lease_id WHERE l.lease_number = 'IMP-V1'"
                    + " ORDER BY cp.valid_from"))
        .extracting(r -> r.get("valid_from").toString(), r -> String.valueOf(r.get("valid_to")))
        .containsExactly(tuple("2024-01-01", "2024-12-31"), tuple("2025-01-01", "null"));
    assertThat(
            jdbc.queryForObject(
                "SELECT rc.monthly_amount FROM rent_component rc"
                    + " JOIN condition_period cp ON cp.id = rc.condition_period_id"
                    + " JOIN lease l ON l.id = cp.lease_id"
                    + " WHERE l.lease_number = 'IMP-V2' AND rc.component_type = 'ADDITIONAL_RENT'",
                String.class))
        .isEqualTo("20.00");
  }

  @Test
  @DisplayName("F-83, F-81: the import is audited with the records per file, no personal data")
  void importAudited() {
    service.importFiles(files(LEASES, CONDITIONS), "admin1");

    assertThat(events.stream(AuditEvent.class))
        .filteredOn(e -> e.action().equals("CSV_IMPORT"))
        .singleElement()
        .satisfies(e -> {
          assertThat(e.actor()).isEqualTo("admin1");
          assertThat(e.details())
              .containsOnly(
                  Map.entry("liegenschaften.csv", "1"),
                  Map.entry("einheiten.csv", "3"),
                  Map.entry("personen.csv", "3"),
                  Map.entry("vertraege.csv", "2"),
                  Map.entry("konditionen.csv", "3"));
        });
  }

  @Test
  @DisplayName("F-83, BR-03: two leases of the upload on the same unit are found by the dry run")
  void occupancyAcrossLeasesOfTheUpload() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1;IMPW1\n"
            + "IMP-V3;Wohnraum;01.06.2024;;3;IMP-P3;IMPW1\n";
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;1;650,00;;180,00;;\n"
            + "IMP-V3;01.06.2024;1;600,00;;170,00;;\n";

    CsvImportResult result = service.dryRun(files(leases, conditions));

    assertThat(result.errors())
        .singleElement()
        .satisfies(e -> {
          assertThat(e.file()).isEqualTo("vertraege.csv");
          assertThat(e.row()).isEqualTo(3);
          assertThat(e.column()).isEqualTo("einheiten");
        });
  }

  @Test
  @DisplayName(
      "F-83, BR-04: a rule of a condition period is reported at its row of konditionen.csv")
  void conditionRuleAtItsRow() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.02.2024;2;650,00;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00;10,00;;\n";

    CsvImportResult result = service.dryRun(files(LEASES, conditions));

    // the first period must start with the lease (01.01.2024)
    assertThat(result.errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(tuple("konditionen.csv", 2, "gueltig_ab"));
  }

  @Test
  @DisplayName("F-83: references, lists and formats of vertraege.csv and konditionen.csv")
  void referencesAndFormats() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|IMP-P9;IMPW1\n"
            + "IMP-V2;Büro;01.13.2024;;drei;IMP-P3;IMPX9\n"
            + "IMP-V4;Wohnraum;01.01.2024;;;IMP-P2;IMPW2:zwei\n"
            + "IMP-V1;Wohnraum;01.01.2024;;;IMP-P2;IMPW2\n";
    String conditions =
        CONDITION_HEADER
            + "IMP-V7;01.01.2024;1;10,00;;;;\n"
            + "IMP-V4;01.01.2024;1;10,005;IMPW1:5,00;;;\n";

    CsvImportResult result = service.dryRun(files(leases, conditions));

    assertThat(texts(result))
        .containsExactly(
            "vertraege.csv, Zeile 2, parteien: Die Person „IMP-P9“ gibt es weder in personen.csv"
                + " noch im Bestand.",
            "vertraege.csv, Zeile 3, vertragsart: Unbekannte Vertragsart „Büro“: erlaubt sind"
                + " WOHNRAUM, GARAGE, STELLPLATZ, GARAGE/STELLPLATZ.",
            "vertraege.csv, Zeile 3, beginn: Ungültiges Datum „01.13.2024“: bitte als TT.MM.JJJJ"
                + " angeben.",
            "vertraege.csv, Zeile 3, kuendigungsfrist_monate: Ungültige Zahl „drei“: bitte eine"
                + " ganze Zahl angeben.",
            "vertraege.csv, Zeile 3, einheiten: Die Einheit „IMPX9“ gibt es weder in einheiten.csv"
                + " noch im Bestand.",
            "vertraege.csv, Zeile 4, einheiten: Ungültiger Anteil „zwei“ bei „IMPW2“: bitte als"
                + " Zahl mit Dezimalkomma angeben, z. B. 0,5 oder 50 %.",
            "vertraege.csv, Zeile 5, vertragsnr: „IMP-V1“ kommt in Zeile 2 schon vor.",
            "konditionen.csv, Zeile 2, vertragsnr: Den Vertrag „IMP-V7“ gibt es nicht in"
                + " vertraege.csv.",
            "konditionen.csv, Zeile 3, kaltmiete: Ungültiger Betrag „10,005“: bitte mit"
                + " Dezimalkomma angeben, z. B. 512,50.");
  }

  @Test
  @DisplayName("F-83: an additional rent must name a unit of its lease")
  void additionalRentOfForeignUnit() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;2;650,00;IMPG1:20,00;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00;10,00;;\n";

    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "konditionen.csv, Zeile 2, zusatzmiete: Die Einheit „IMPG1“ gehört nicht zum Vertrag"
                + " IMP-V1.");
  }

  @Test
  @DisplayName("F-83: a unit code that exists in two properties is ambiguous and reported")
  void ambiguousUnitCode() {
    String propertiesCsv = PROPERTIES + "IMP-BW;Haus Birkenweg;Birkenweg 7;42651;Solingen\n";
    String units = UNITS + "IMP-BW;IMPW1;Wohnung;EG;70,0\n";
    UploadedFiles files =
        new UploadedFiles(
            csv(propertiesCsv), csv(units), csv(PERSONS), csv(LEASES), csv(CONDITIONS));

    assertThat(texts(service.dryRun(files)))
        .containsExactly(
            "vertraege.csv, Zeile 2, einheiten: Das Kürzel „IMPW1“ ist nicht eindeutig, es gibt die"
                + " Einheit in mehreren Liegenschaften (Haus Birkenweg, Haus Lindenweg). Bitte die"
                + " Liegenschaft in der Spalte liegenschaft_kuerzel angeben.");
  }

  @Test
  @DisplayName("F-83: a unit code in two properties with the same name is still ambiguous")
  void ambiguousUnitCodeWithSamePropertyName() {
    String propertiesCsv = PROPERTIES + "IMP-LW2;Haus Lindenweg;Lindenweg 9;42651;Solingen\n";
    String units = UNITS + "IMP-LW2;IMPW1;Wohnung;EG;70,0\n";
    UploadedFiles files =
        new UploadedFiles(
            csv(propertiesCsv), csv(units), csv(PERSONS), csv(LEASES), csv(CONDITIONS));

    assertThat(texts(service.dryRun(files)))
        .containsExactly(
            "vertraege.csv, Zeile 2, einheiten: Das Kürzel „IMPW1“ ist nicht eindeutig, es gibt die"
                + " Einheit in mehreren Liegenschaften (Haus Lindenweg, Haus Lindenweg). Bitte die"
                + " Liegenschaft in der Spalte liegenschaft_kuerzel angeben.");
  }

  static final String LEASE_HEADER_WITH_PROPERTY =
      "vertragsnr;vertragsart;beginn;ende;kuendigungsfrist_monate;parteien;einheiten;"
          + "liegenschaft_kuerzel\n";
  static final String SECOND_PROPERTY =
      PROPERTIES + "IMP-BW;Haus Birkenweg;Birkenweg 7;42651;Solingen\n";

  @Test
  @DisplayName("F-83: liegenschaft_kuerzel in vertraege.csv resolves a code used by two properties")
  void propertyColumnResolvesAmbiguousCode() {
    String units = UNITS + "IMP-BW;IMPW1;Wohnung;EG;70,0\n";
    String leases =
        LEASE_HEADER_WITH_PROPERTY
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|IMP-P2;IMPW1:1;imp-bw\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1;\n";
    UploadedFiles files =
        new UploadedFiles(
            csv(SECOND_PROPERTY), csv(units), csv(PERSONS), csv(leases), csv(CONDITIONS));

    assertThat(texts(service.dryRun(files))).isEmpty();
    assertThat(texts(service.importFiles(files, "admin1"))).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT p.code FROM lease_unit lu JOIN lease l ON l.id = lu.lease_id"
                    + " JOIN rental_unit u ON u.id = lu.rental_unit_id"
                    + " JOIN property p ON p.id = u.property_id WHERE l.lease_number = 'IMP-V1'",
                String.class))
        .isEqualTo("IMP-BW");
  }

  @Test
  @DisplayName("F-83: an unknown liegenschaft_kuerzel or a unit outside that property is reported")
  void propertyColumnErrors() {
    String leases =
        LEASE_HEADER_WITH_PROPERTY
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|IMP-P2;IMPW1:1;IMP-XX\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1;\n";

    assertThat(texts(service.dryRun(files(leases, CONDITIONS))))
        .containsExactly(
            "vertraege.csv, Zeile 2, liegenschaft_kuerzel: Die Liegenschaft „IMP-XX“ gibt es weder"
                + " in liegenschaften.csv noch im Bestand.");
    UploadedFiles otherProperty =
        new UploadedFiles(
            csv(SECOND_PROPERTY),
            csv(UNITS),
            csv(PERSONS),
            csv(leases.replace("IMP-XX", "IMP-BW")),
            csv(CONDITIONS));
    assertThat(texts(service.dryRun(otherProperty)))
        .containsExactly(
            "vertraege.csv, Zeile 2, einheiten: Die Einheit „IMPW1“ gibt es in der Liegenschaft"
                + " „IMP-BW“ weder in einheiten.csv noch im Bestand.");
  }

  @Test
  @DisplayName(
      "F-83: a unit row without liegenschaft_kuerzel is reported, the dry run doesn't crash")
  void unitRowWithoutProperty() {
    String units = UNITS + ";IMPW9;Wohnung;DG;40,0\n";

    CsvImportResult result =
        service.dryRun(
            new UploadedFiles(
                csv(PROPERTIES), csv(units), csv(PERSONS), csv(LEASES), csv(CONDITIONS)));

    assertThat(texts(result))
        .containsExactly("einheiten.csv, Zeile 5, liegenschaft_kuerzel: Pflichtfeld");
  }

  @Test
  @DisplayName("F-83: the import counts new, updated and unchanged records per file")
  void countsChanges() {
    service.importFiles(
        new UploadedFiles(csv(PROPERTIES), csv(UNITS), csv(PERSONS), null, null), "admin1");
    String persons =
        PERSONS.replace("IMP-P3;Herr;Paul;Garagner", "IMP-P3;Herr;Paul;Garagenmann")
            + "IMP-P4;Frau;Ida;Neumann\n";

    // importFiles again, not dryRun: the dry run's own transaction would wait for the rows the
    // test transaction has written but not committed
    CsvImportResult result =
        service.importFiles(
            new UploadedFiles(
                csv(PROPERTIES), csv(UNITS), csv(persons), csv(LEASES), csv(CONDITIONS)),
            "admin1");

    assertThat(texts(result)).isEmpty();
    assertThat(result.changes())
        .containsExactly(
            Map.entry("liegenschaften.csv", new CsvImportResult.Changes(0, 0, 1)),
            Map.entry("einheiten.csv", new CsvImportResult.Changes(0, 0, 3)),
            Map.entry("personen.csv", new CsvImportResult.Changes(1, 1, 2)),
            Map.entry("vertraege.csv", new CsvImportResult.Changes(2, 0, 0)),
            Map.entry("konditionen.csv", new CsvImportResult.Changes(3, 0, 0)));
  }

  @Test
  @DisplayName("F-83: an amount too large for the database is a row and column error")
  void amountTooLarge() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;2;1234567890123;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:1234567890123,00;10,00;;\n";

    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "konditionen.csv, Zeile 2, kaltmiete: Der Betrag „1234567890123“ ist zu groß:"
                + " höchstens 999999999999,99.",
            "konditionen.csv, Zeile 3, zusatzmiete: Der Betrag „1234567890123,00“ ist zu groß:"
                + " höchstens 999999999999,99. (bei „IMPG1“)");
  }

  @Test
  @DisplayName("F-83: a unit named twice in zusatzmiete is reported regardless of case")
  void additionalRentUnitTwiceIgnoringCase() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;2;650,00;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00|impg1:5,00;10,00;;\n";

    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "konditionen.csv, Zeile 3, zusatzmiete: Die Einheit „impg1“ ist doppelt angegeben.");
  }

  @Test
  @DisplayName("F-83: a trailing | in a list is an empty entry and reported")
  void trailingSeparatorIsEmptyEntry() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|;IMPW1:1\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1\n";

    assertThat(texts(service.dryRun(files(leases, CONDITIONS))))
        .containsExactly(
            "vertraege.csv, Zeile 2, parteien: Leerer Eintrag: Personennummern bitte mit | trennen,"
                + " z. B. P1|P2.");
  }

  @Test
  @DisplayName("F-83, BR-09: household size is required, prepayments are reported in their column")
  void conditionAmounts() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;;650,00;;180,00;-90,00;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00|IMPG1:5,00;10,00;;-1,00\n";

    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "konditionen.csv, Zeile 2, personen_haushalt: Pflichtfeld",
            "konditionen.csv, Zeile 2, vz_heizkosten: Die Vorauszahlung darf nicht negativ sein.",
            "konditionen.csv, Zeile 3, zusatzmiete: Die Einheit „IMPG1“ ist doppelt angegeben.",
            "konditionen.csv, Zeile 3, vz_hausstrom_wasser: Die Vorauszahlung darf nicht negativ"
                + " sein.");
  }

  @Test
  @DisplayName("F-83, BR-02: a lease ending before its start is reported at its row")
  void endBeforeStart() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;31.12.2023;3;IMP-P1|IMP-P2;IMPW1:1\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1\n";

    CsvImportResult result = service.dryRun(files(leases, CONDITIONS));

    assertThat(result.errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(tuple("vertraege.csv", 2, "ende"));
  }

  @Test
  @DisplayName("F-83: with errors in the master data, leases may still reference its records")
  void masterDataErrorsKeepReferences() {
    String units = UNITS.replace("IMPW2;Wohnung;OG;55,0", "IMPW2;Wohnung;OG;");

    CsvImportResult result =
        service.dryRun(
            new UploadedFiles(
                csv(PROPERTIES), csv(units), csv(PERSONS), csv(LEASES), csv(CONDITIONS)));

    assertThat(texts(result))
        .containsExactly("einheiten.csv, Zeile 3, wohnflaeche_qm: Pflichtfeld bei WOHNUNG");
    // the lease rules need the written master data, so the page says they are still open
    assertThat(result.warnings()).anyMatch(w -> w.contains("Vertragsregeln"));
  }

  @Test
  @DisplayName("F-83: konditionen.csv needs vertraege.csv; an empty upload is rejected")
  void conditionsNeedLeases() {
    CsvImportResult result =
        service.dryRun(new UploadedFiles(null, null, null, null, csv(CONDITIONS)));
    assertThat(texts(result))
        .containsExactly(
            "konditionen.csv: konditionen.csv kann nur zusammen mit vertraege.csv importiert"
                + " werden.");

    assertThatThrownBy(() -> service.dryRun(new UploadedFiles(null, null, null, null, null)))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Bitte mindestens eine Datei auswählen.");
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName("F-83: an error in the last file leaves the database unchanged (all or nothing)")
  void errorInLastFileImportsNothing() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;2;650,00;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;fünfzig;;10,00;;\n";

    CsvImportResult result = service.importFiles(files(LEASES, conditions), "admin1");

    assertThat(result.imported()).isFalse();
    assertThat(texts(result))
        .containsExactly(
            "konditionen.csv, Zeile 3, kaltmiete: Ungültiger Betrag „fünfzig“: bitte mit"
                + " Dezimalkomma angeben, z. B. 512,50.");
    // committed state, seen outside any test transaction: nothing of the upload exists
    assertThat(properties.findByCode("IMP-LW")).isEmpty();
    assertThat(leaseCount("IMP-V1")).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM person WHERE person_number LIKE 'IMP-P%'", Integer.class))
        .isZero();
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  @DisplayName(
      "F-83, UC-13: a lease rule failing after the master data was written leaves nothing behind")
  void leaseRuleAfterMasterDataImportsNothing() {
    // master data and formats are valid; only the lease module rejects IMP-V1 (BR-04: the first
    // period must start with the lease), after properties, units and persons were written
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.02.2024;2;650,00;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00;10,00;;\n";

    CsvImportResult result = service.importFiles(files(LEASES, conditions), "admin1");

    assertThat(result.imported()).isFalse();
    assertThat(result.errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(tuple("konditionen.csv", 2, "gueltig_ab"));
    // committed state, seen outside any test transaction: nothing of the upload exists
    assertThat(properties.findByCode("IMP-LW")).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM rental_unit WHERE code LIKE 'IMP%'", Integer.class))
        .isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM person WHERE person_number LIKE 'IMP-P%'", Integer.class))
        .isZero();
    assertThat(leaseCount("IMP-V1")).isZero();
    assertThat(leaseCount("IMP-V2")).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM condition_period cp JOIN lease l ON l.id = cp.lease_id"
                    + " WHERE l.lease_number LIKE 'IMP-V%'",
                Integer.class))
        .isZero();
  }

  @Test
  @DisplayName("BR-02: a lease on units of two properties is rejected at its row and column")
  void unitsOfTwoProperties() {
    String units = UNITS + "IMP-BW;IMPB1;Wohnung;EG;70,0\n";
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1|IMP-P2;IMPW1|IMPB1\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1\n";
    UploadedFiles files =
        new UploadedFiles(
            csv(SECOND_PROPERTY), csv(units), csv(PERSONS), csv(leases), csv(CONDITIONS));

    assertThat(service.dryRun(files).errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(tuple("vertraege.csv", 2, "einheiten"));
  }

  @Test
  @DisplayName("BR-02: a lease without a party or without a unit is rejected at its row")
  void leaseWithoutPartyOrUnit() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;;3;;IMPW1:1\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;\n";

    assertThat(texts(service.dryRun(files(leases, CONDITIONS))))
        .containsExactly(
            "vertraege.csv, Zeile 2, parteien: Pflichtfeld",
            "vertraege.csv, Zeile 3, einheiten: Pflichtfeld");
  }

  @Test
  @DisplayName("BR-04: a condition period starting after the lease end is rejected at its row")
  void conditionAfterLeaseEnd() {
    String leases =
        LEASE_HEADER
            + "IMP-V1;Wohnraum;01.01.2024;31.12.2024;3;IMP-P1|IMP-P2;IMPW1:1\n"
            + "IMP-V2;Garage;01.03.2024;;1;IMP-P3;IMPG1\n";

    // the period of 01.01.2025 (row 2) starts after the lease end of 31.12.2024
    assertThat(service.dryRun(files(leases, CONDITIONS)).errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column, ImportError::cause)
        .containsExactly(
            tuple(
                "konditionen.csv",
                2,
                "gueltig_ab",
                "Eine Konditionsperiode darf nicht nach dem Mietende beginnen."));
  }

  @Test
  @DisplayName("BR-04: rejects a lease without conditions on import, at the lease number")
  void leaseWithoutConditions() {
    String conditions = CONDITION_HEADER + "IMP-V2;01.03.2024;1;50,00;IMPG1:20,00;10,00;;\n";

    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "vertraege.csv, Zeile 2, vertragsnr: Bitte mindestens eine Konditionsperiode angeben."
                + " (keine Zeile in konditionen.csv)");
    // without konditionen.csv at all, every lease is reported
    assertThat(service.dryRun(files(LEASES, null)).errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(
            tuple("vertraege.csv", 2, "vertragsnr"), tuple("vertraege.csv", 3, "vertragsnr"));
  }

  @Test
  @DisplayName("BR-04: two condition periods of a lease on the same day are rejected")
  void conditionsOnTheSameDay() {
    String conditions = CONDITIONS + "IMP-V1;01.01.2025;3;700,00;;190,00;95,00;\n";

    // gaps and overlaps can't occur: each period runs until the day before the next one
    assertThat(texts(service.dryRun(files(LEASES, conditions))))
        .containsExactly(
            "konditionen.csv, Zeile 5, gueltig_ab: Für diesen Vertrag gibt es in Zeile 2 schon"
                + " eine Kondition ab diesem Datum.");
  }

  @Test
  @DisplayName("BR-09: negative amounts are rejected at their row and column")
  void negativeAmounts() {
    String conditions =
        CONDITION_HEADER
            + "IMP-V1;01.01.2024;2;-650,00;;180,00;;\n"
            + "IMP-V2;01.03.2024;1;50,00;IMPG1:-20,00;-10,00;;\n";

    assertThat(service.dryRun(files(LEASES, conditions)).errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(
            tuple("konditionen.csv", 2, "kaltmiete"),
            tuple("konditionen.csv", 3, "vz_betriebskosten"));
    // without the negative prepayment, the negative additional rent is reported in its column
    String onlyAdditionalRent = CONDITIONS.replace("IMPG1:20,00", "IMPG1:-20,00");
    assertThat(service.dryRun(files(LEASES, onlyAdditionalRent)).errors())
        .extracting(ImportError::file, ImportError::row, ImportError::column)
        .containsExactly(tuple("konditionen.csv", 4, "zusatzmiete"));
    // a negative household size is not a whole number
    String negativeHousehold = CONDITIONS.replace("IMP-V1;01.01.2025;2;", "IMP-V1;01.01.2025;-2;");
    assertThat(texts(service.dryRun(files(LEASES, negativeHousehold))))
        .containsExactly(
            "konditionen.csv, Zeile 2, personen_haushalt: Ungültige Zahl „-2“: bitte eine ganze"
                + " Zahl angeben.");
  }

  @Test
  @DisplayName("BR-09: a flat with 0 persons is imported, with a warning in dry run and result")
  void emptyHouseholdWarns() {
    String conditions = CONDITIONS.replace("IMP-V1;01.01.2025;2;", "IMP-V1;01.01.2025;0;");

    CsvImportResult checked = service.dryRun(files(LEASES, conditions));
    CsvImportResult imported = service.importFiles(files(LEASES, conditions), "admin1");

    assertThat(texts(checked)).isEmpty();
    assertThat(checked.warnings())
        .singleElement()
        .asString()
        .startsWith("vertraege.csv, Zeile 2 (IMP-V1): ")
        .contains("0 Personen im Haushalt");
    assertThat(imported.imported()).isTrue();
    assertThat(imported.warnings()).isEqualTo(checked.warnings());
    assertThat(leaseCount("IMP-V1")).isOne();
  }

  @Test
  @DisplayName("F-83: missing required and unknown columns of the lease files name file and column")
  void leaseFileHeaders() {
    // an unknown column is an error, not ignored (CsvTable); known columns are listed first
    String leases =
        LEASE_HEADER.replace(";parteien", ";mieter")
            + "IMP-V1;Wohnraum;01.01.2024;;3;IMP-P1;IMPW1\n";
    String conditions =
        CONDITION_HEADER.replace("kaltmiete", "grundmiete") + "IMP-V1;01.01.2024;2;650,00;;;;\n";

    assertThat(texts(service.dryRun(files(leases, conditions))))
        .containsExactly(
            "vertraege.csv, Zeile 1, parteien: Die Pflichtspalte fehlt.",
            "vertraege.csv, Zeile 1, mieter: Unbekannte Spalte.",
            "konditionen.csv, Zeile 1, kaltmiete: Die Pflichtspalte fehlt.",
            "konditionen.csv, Zeile 1, grundmiete: Unbekannte Spalte.");
  }

  @Test
  @WithMockUser(roles = "CLERK")
  @DisplayName("F-83: only administrators may run the CSV import")
  void onlyAdmins() {
    assertThatThrownBy(() -> service.dryRun(files(LEASES, CONDITIONS)))
        .isInstanceOf(AccessDeniedException.class);
    assertThatThrownBy(() -> service.importFiles(files(LEASES, CONDITIONS), "sb1"))
        .isInstanceOf(AccessDeniedException.class);
  }

  @Test
  @DisplayName("NF-25: 1,000 records including the dry run take at most 60 seconds")
  void thousandRecords() {
    StringBuilder units =
        new StringBuilder("liegenschaft_kuerzel;einheit_kuerzel;typ;lage;" + "wohnflaeche_qm\n");
    StringBuilder persons = new StringBuilder("personennr;anrede;vorname;nachname\n");
    StringBuilder leases = new StringBuilder(LEASE_HEADER);
    StringBuilder conditions = new StringBuilder(CONDITION_HEADER);
    for (int i = 1; i <= 250; i++) {
      units.append("IMP-LW;IMPM").append(i).append(";Wohnung;Nr. ").append(i).append(";50,0\n");
      persons.append("IMP-M").append(i).append(";Herr;Max;Massen").append(i).append('\n');
      leases
          .append("IMP-M")
          .append(i)
          .append(";Wohnraum;01.01.2025;;3;IMP-M")
          .append(i)
          .append(";IMPM")
          .append(i)
          .append('\n');
      conditions.append("IMP-M").append(i).append(";01.01.2025;1;500,00;;150,00;80,00;\n");
    }
    UploadedFiles files =
        new UploadedFiles(
            csv(PROPERTIES),
            csv(units.toString()),
            csv(persons.toString()),
            csv(leases.toString()),
            csv(conditions.toString()));

    long start = System.nanoTime();
    CsvImportResult checked = service.dryRun(files);
    CsvImportResult imported = service.importFiles(files, "admin1");
    Duration took = Duration.ofNanos(System.nanoTime() - start);

    assertThat(texts(checked)).isEmpty();
    assertThat(imported.imported()).isTrue();
    assertThat(imported.rows().values().stream().mapToInt(Integer::intValue).sum()).isEqualTo(1001);
    assertThat(took).isLessThanOrEqualTo(Duration.ofSeconds(60));
  }
}
