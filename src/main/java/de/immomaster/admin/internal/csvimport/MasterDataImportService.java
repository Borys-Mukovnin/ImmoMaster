package de.immomaster.admin.internal.csvimport;

import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.UnitType;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CSV import of properties, rental units and persons (F-83, S-04, T-27). The dry run checks all
 * files completely and collects every error with file, row, column and cause; nothing is written.
 * The import writes only if all files are free of errors, in one transaction.
 *
 * <p>Field rules (BR-01, BR-06, BR-07, BR-11) come from masterdata's records and are checked with
 * the same {@link Validator} as the forms. References use business keys: a unit's property may be
 * in the same upload or exist already. Existing keys are reported, never updated (decision {@code
 * docs/decisions/2026-12-03-admin-csv-import-master-data.md}).
 */
@Service
public class MasterDataImportService {

  private static final Map<String, UnitType> UNIT_TYPES =
      Map.of(
          "WOHNUNG", UnitType.APARTMENT,
          "GARAGE", UnitType.GARAGE,
          "STELLPLATZ", UnitType.PARKING_SPACE,
          "SPEICHER", UnitType.STORAGE,
          "KELLER", UnitType.STORAGE,
          "SONSTIGES", UnitType.OTHER);

  private static final Map<String, String> PROPERTY_COLUMNS =
      Map.ofEntries(
          Map.entry("code", "liegenschaft_kuerzel"),
          Map.entry("name", "bezeichnung"),
          Map.entry("street", "strasse"),
          Map.entry("houseNumber", "strasse"),
          Map.entry("postalCode", "plz"),
          Map.entry("city", "ort"),
          Map.entry("signatory", "unterzeichner"),
          Map.entry("bankAccountIban", "iban_mietkonto"),
          Map.entry("bankAccountBic", "bic"),
          Map.entry("fuelType", "brennstoff"),
          Map.entry("heatingConsumptionShare", "anteil_verbrauch_heizung"));

  private static final Map<String, String> UNIT_COLUMNS =
      Map.of(
          "code", "einheit_kuerzel",
          "unitType", "typ",
          "location", "lage",
          "livingArea", "wohnflaeche_qm",
          "rentableFrom", "vermietbar_ab",
          "rentableUntil", "vermietbar_ab");

  private static final Map<String, String> PERSON_COLUMNS =
      Map.ofEntries(
          Map.entry("personNumber", "personennr"),
          Map.entry("salutation", "anrede"),
          Map.entry("firstName", "vorname"),
          Map.entry("lastName", "nachname"),
          Map.entry("birthDate", "geburtsdatum"),
          Map.entry("phone", "telefon"),
          Map.entry("mobile", "mobil"),
          Map.entry("email", "email"),
          Map.entry("street", "strasse"),
          Map.entry("houseNumber", "strasse"),
          Map.entry("postalCode", "plz"),
          Map.entry("city", "ort"),
          Map.entry("iban", "iban"),
          Map.entry("bic", "bic"),
          Map.entry("directDebitMandate", "lastschrift"));

  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final PersonService persons;
  private final Validator validator;

  MasterDataImportService(
      PropertyService properties,
      RentalUnitService rentalUnits,
      PersonService persons,
      Validator validator) {
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.validator = validator;
  }

  /**
   * Checks the files completely without writing anything (Probelauf).
   *
   * @param files the uploaded files; at least one
   * @return every error of every file, and the number of records
   * @throws BusinessException if no file is given
   */
  @Transactional(readOnly = true)
  @PreAuthorize("hasRole('ADMIN')")
  public ImportReport dryRun(ImportFiles files) {
    return check(files).report(false);
  }

  /**
   * Checks the files like {@link #dryRun} and, only if there is no error, creates all properties,
   * rental units and persons in one transaction (all or nothing).
   *
   * @param files the uploaded files; at least one
   * @return the errors if nothing was imported, otherwise the numbers of created records
   * @throws BusinessException if no file is given, or with masterdata's message if a write fails
   *     (e.g. someone created the same key in the meantime); then nothing is imported
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public ImportReport importFiles(ImportFiles files) {
    Plan plan = check(files);
    if (!plan.errors.isEmpty()) {
      return plan.report(false);
    }
    Map<String, Long> propertyIds = new HashMap<>();
    for (PropertyData data : plan.properties) {
      propertyIds.put(key(data.code()), properties.create(data));
    }
    for (UnitRow unit : plan.units) {
      Long propertyId = propertyIds.get(key(unit.propertyCode()));
      if (propertyId == null) {
        propertyId =
            properties
                .findByCode(unit.propertyCode())
                .orElseThrow(() ->
                    new BusinessException(
                        "Die Liegenschaft „"
                            + unit.propertyCode()
                            + "“ wurde während des Imports gelöscht. Es wurde nichts"
                            + " importiert."))
                .id();
      }
      rentalUnits.create(propertyId, unit.data());
    }
    for (PersonData data : plan.persons) {
      persons.create(data);
    }
    return plan.report(true);
  }

  private Plan check(ImportFiles files) {
    if (files == null || files.isEmpty()) {
      throw new BusinessException("Bitte mindestens eine Datei auswählen.");
    }
    Plan plan = new Plan();
    CsvTable propertyTable =
        files.properties() == null
            ? null
            : CsvTable.read(CsvFile.PROPERTIES, files.properties(), plan.errors);
    // without a readable liegenschaften.csv the property references of the units can't be checked
    boolean propertiesKnown = files.properties() == null || propertyTable != null;
    Map<String, Integer> propertyRows = new HashMap<>();
    if (propertyTable != null) {
      checkProperties(propertyTable, plan, propertyRows);
    }
    if (files.rentalUnits() != null) {
      CsvTable table = CsvTable.read(CsvFile.RENTAL_UNITS, files.rentalUnits(), plan.errors);
      if (table != null) {
        checkUnits(table, plan, propertyRows, propertiesKnown);
      }
    }
    if (files.persons() != null) {
      CsvTable table = CsvTable.read(CsvFile.PERSONS, files.persons(), plan.errors);
      if (table != null) {
        checkPersons(table, plan);
      }
    }
    return plan;
  }

  private void checkProperties(CsvTable table, Plan plan, Map<String, Integer> rows) {
    for (CsvTable.Row row : table.rows()) {
      RowCheck c = new RowCheck(CsvFile.PROPERTIES, table, row, plan.errors);
      String[] street = c.streetAndNumber("strasse", true);
      PropertyData data =
          new PropertyData(
              c.text("liegenschaft_kuerzel"),
              c.text("bezeichnung"),
              street[0],
              street[1],
              c.text("plz"),
              c.text("ort"),
              null,
              null,
              c.text("unterzeichner"),
              c.text("iban_mietkonto"),
              c.text("bic"),
              null,
              null,
              c.text("brennstoff"),
              c.decimal("anteil_verbrauch_heizung"),
              null);
      c.validate(validator, data, PROPERTY_COLUMNS, field -> null);
      if (data.code() != null) {
        Integer earlier = rows.putIfAbsent(key(data.code()), row.number());
        if (earlier != null) {
          c.error("liegenschaft_kuerzel", duplicate(data.code(), earlier));
        } else if (properties.findByCode(data.code()).isPresent()) {
          c.error(
              "liegenschaft_kuerzel",
              "Die Liegenschaft „" + data.code() + "“ gibt es bereits; sie wird nicht geändert.");
        }
      }
      plan.properties.add(data);
    }
  }

  private void checkUnits(
      CsvTable table, Plan plan, Map<String, Integer> propertyRows, boolean propertiesKnown) {
    Map<String, Integer> rows = new HashMap<>();
    for (CsvTable.Row row : table.rows()) {
      RowCheck c = new RowCheck(CsvFile.RENTAL_UNITS, table, row, plan.errors);
      String propertyCode = c.text("liegenschaft_kuerzel");
      String type = c.text("typ");
      UnitType unitType = null;
      if (type != null) {
        unitType = UNIT_TYPES.get(type.toUpperCase(Locale.ROOT));
        if (unitType == null) {
          c.error(
              "typ",
              "Unbekannter Typ „"
                  + type
                  + "“: erlaubt sind WOHNUNG, GARAGE, STELLPLATZ, SPEICHER, KELLER, SONSTIGES.");
        }
      }
      RentalUnitData data =
          new RentalUnitData(
              c.text("einheit_kuerzel"),
              unitType,
              c.text("lage"),
              c.decimal("wohnflaeche_qm"),
              null,
              c.date("vermietbar_ab"),
              null);
      c.required("lage");
      // T-27: "Pflichtfeld bei WOHNUNG"
      c.validate(
          validator,
          data,
          UNIT_COLUMNS,
          field ->
              field.equals("livingArea") && type != null
                  ? "Pflichtfeld bei " + type.toUpperCase(Locale.ROOT)
                  : null);

      if (propertyCode == null) {
        c.error("liegenschaft_kuerzel", "Pflichtfeld");
        plan.units.add(new UnitRow(null, data));
        continue;
      }
      Optional<PropertySummary> existing = Optional.empty();
      if (!propertyRows.containsKey(key(propertyCode))) {
        existing = properties.findByCode(propertyCode);
        if (existing.isEmpty() && propertiesKnown) {
          c.error(
              "liegenschaft_kuerzel",
              "Die Liegenschaft „"
                  + propertyCode
                  + "“ gibt es weder in liegenschaften.csv noch im Bestand.");
        }
      }
      if (data.code() != null) {
        Integer earlier =
            rows.putIfAbsent(key(propertyCode) + "\n" + key(data.code()), row.number());
        if (earlier != null) {
          c.error("einheit_kuerzel", duplicate(data.code(), earlier));
        } else if (existing.isPresent()
            && rentalUnits.findByCode(existing.get().id(), data.code()).isPresent()) {
          c.error(
              "einheit_kuerzel",
              "Die Einheit „"
                  + data.code()
                  + "“ gibt es in der Liegenschaft „"
                  + propertyCode
                  + "“ bereits; sie wird nicht geändert.");
        }
      }
      plan.units.add(new UnitRow(propertyCode, data));
    }
  }

  private void checkPersons(CsvTable table, Plan plan) {
    Map<String, Integer> rows = new HashMap<>();
    for (CsvTable.Row row : table.rows()) {
      RowCheck c = new RowCheck(CsvFile.PERSONS, table, row, plan.errors);
      String[] street = c.streetAndNumber("strasse", false);
      PersonData data =
          new PersonData(
              c.text("personennr"),
              c.text("anrede"),
              null,
              c.text("vorname"),
              c.text("nachname"),
              c.date("geburtsdatum"),
              c.text("telefon"),
              c.text("mobil"),
              c.text("email"),
              street[0],
              street[1],
              c.text("plz"),
              c.text("ort"),
              c.text("iban"),
              c.text("bic"),
              c.yesNo("lastschrift"),
              null,
              null);
      c.required("anrede");
      c.required("vorname");
      c.validate(validator, data, PERSON_COLUMNS, field -> null);
      String number = c.text("personennr");
      if (number == null) {
        // the business key is optional in masterdata, but leases reference persons by it
        c.error("personennr", "Pflichtfeld");
      } else {
        Integer earlier = rows.putIfAbsent(key(number), row.number());
        if (earlier != null) {
          c.error("personennr", duplicate(number, earlier));
        } else if (persons.findByPersonNumber(number).isPresent()) {
          c.error(
              "personennr",
              "Die Person „" + number + "“ gibt es bereits; sie wird nicht geändert.");
        }
      }
      plan.persons.add(data);
    }
  }

  private static String duplicate(String key, int earlierRow) {
    return "„" + key + "“ kommt in Zeile " + earlierRow + " schon vor.";
  }

  /** Business keys are unique ignoring case. */
  private static String key(String code) {
    return code.strip().toLowerCase(Locale.ROOT);
  }

  /** By file, row and column as in spec 5.1; whole-file and whole-row errors first. */
  private static final Comparator<ImportError> ORDER =
      Comparator.comparing((ImportError e) -> file(e.file()).ordinal())
          .thenComparing(ImportError::row, Comparator.nullsFirst(Comparator.naturalOrder()))
          .thenComparing(e -> columnIndex(file(e.file()), e.column()));

  private static CsvFile file(String fileName) {
    for (CsvFile file : CsvFile.values()) {
      if (file.fileName().equals(fileName)) {
        return file;
      }
    }
    throw new IllegalArgumentException(fileName);
  }

  /** Unknown columns (header errors) after the known ones; the sort keeps their order. */
  private static int columnIndex(CsvFile file, String column) {
    if (column == null) {
      return -1;
    }
    int index = file.columns().indexOf(column);
    return index < 0 ? Integer.MAX_VALUE : index;
  }

  private record UnitRow(String propertyCode, RentalUnitData data) {}

  /** What the files contain and what is wrong with them. */
  private static final class Plan {
    final List<ImportError> errors = new ArrayList<>();
    final List<PropertyData> properties = new ArrayList<>();
    final List<UnitRow> units = new ArrayList<>();
    final List<PersonData> persons = new ArrayList<>();

    ImportReport report(boolean imported) {
      List<ImportError> sorted = new ArrayList<>(errors);
      sorted.sort(ORDER);
      return new ImportReport(sorted, properties.size(), units.size(), persons.size(), imported);
    }
  }
}
