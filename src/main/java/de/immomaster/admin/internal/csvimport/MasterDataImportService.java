package de.immomaster.admin.internal.csvimport;

import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonDetails;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitDetails;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.UnitType;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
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
 * in the same upload or exist already. A row with an existing key updates that record: an empty
 * cell or a missing column keeps the stored value, fields the CSV doesn't know stay as they are,
 * and unchanged records are not written (decision {@code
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
  private final WriteBatches batches;

  MasterDataImportService(
      PropertyService properties,
      RentalUnitService rentalUnits,
      PersonService persons,
      Validator validator,
      WriteBatches batches) {
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.validator = validator;
    this.batches = batches;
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
   * Checks the files like {@link #dryRun} and, only if there is no error, creates the new and
   * updates the changed properties, rental units and persons in one transaction (all or nothing).
   * Unchanged records are not written.
   *
   * @param files the uploaded files; at least one
   * @return the errors if nothing was imported, otherwise the numbers of records
   * @throws BusinessException if no file is given, or with masterdata's message if a write fails
   *     (e.g. someone created the same key in the meantime); then nothing is imported
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone changed a record
   *     between the check and the write (F-85); then nothing is imported
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public ImportReport importFiles(ImportFiles files) {
    Plan plan = check(files);
    if (!plan.errors.isEmpty()) {
      return plan.report(false);
    }
    write(plan);
    return plan.report(true);
  }

  /**
   * Writes a checked plan without errors: new records are created, changed ones updated. Runs in
   * the caller's transaction; the combined import ({@link CsvImportService}) imports the leases
   * after it.
   */
  void write(Plan plan) {
    int written = 0;
    Map<String, Long> propertyIds = new HashMap<>();
    for (Entry<PropertyData> property : plan.properties) {
      batches.written(++written);
      long id;
      if (property.isNew()) {
        id = properties.create(property.data());
      } else {
        id = property.id();
        if (property.changed()) {
          properties.update(id, property.data(), property.version());
        }
      }
      propertyIds.put(key(property.data().code()), id);
    }
    for (UnitEntry unit : plan.units) {
      batches.written(++written);
      Entry<RentalUnitData> entry = unit.entry();
      if (!entry.isNew()) {
        if (entry.changed()) {
          rentalUnits.update(entry.id(), entry.data(), entry.version());
        }
        continue;
      }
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
      rentalUnits.create(propertyId, entry.data());
    }
    for (Entry<PersonData> person : plan.persons) {
      batches.written(++written);
      if (person.isNew()) {
        persons.create(person.data());
      } else if (person.changed()) {
        persons.update(person.id(), person.data(), person.version());
      }
    }
  }

  /** Checks the master data files; nothing is written. */
  Plan check(ImportFiles files) {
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
      String code = c.text("liegenschaft_kuerzel");
      boolean duplicate = false;
      if (code != null) {
        Integer earlier = rows.putIfAbsent(key(code), row.number());
        if (earlier != null) {
          c.error("liegenschaft_kuerzel", duplicate(code, earlier));
          duplicate = true;
        }
      }
      if (duplicate) {
        plan.properties.add(Entry.duplicate());
        continue;
      }
      PropertyDetails existing =
          code == null
              ? null
              : properties
                  .findByCode(code)
                  .flatMap(p -> properties.findDetails(p.id()))
                  .orElse(null);
      PropertyData old = existing == null ? null : existing.data();
      String[] street = c.streetAndNumber("strasse", true);
      boolean streetGiven = c.text("strasse") != null;
      PropertyData data =
          new PropertyData(
              old == null ? code : old.code(),
              or(c.text("bezeichnung"), old, PropertyData::name),
              streetGiven ? street[0] : or(null, old, PropertyData::street),
              streetGiven ? street[1] : or(null, old, PropertyData::houseNumber),
              or(c.text("plz"), old, PropertyData::postalCode),
              or(c.text("ort"), old, PropertyData::city),
              or(null, old, PropertyData::landlord),
              or(null, old, PropertyData::sender),
              or(c.text("unterzeichner"), old, PropertyData::signatory),
              or(c.text("iban_mietkonto"), old, PropertyData::bankAccountIban),
              or(c.text("bic"), old, PropertyData::bankAccountBic),
              or(null, old, PropertyData::bankName),
              or(null, old, PropertyData::heatingType),
              or(c.text("brennstoff"), old, PropertyData::fuelType),
              orNumber(
                  c.decimal("anteil_verbrauch_heizung"),
                  old,
                  PropertyData::heatingConsumptionShare),
              or(null, old, PropertyData::baseCostAllocationKey));
      c.validate(validator, data, PROPERTY_COLUMNS, field -> null);
      plan.properties.add(
          existing == null
              ? Entry.created(data)
              : Entry.existing(existing.id(), existing.version(), data, !data.equals(old)));
    }
  }

  private void checkUnits(
      CsvTable table, Plan plan, Map<String, Integer> propertyRows, boolean propertiesKnown) {
    Map<String, Integer> rows = new HashMap<>();
    for (CsvTable.Row row : table.rows()) {
      RowCheck c = new RowCheck(CsvFile.RENTAL_UNITS, table, row, plan.errors);
      String propertyCode = c.text("liegenschaft_kuerzel");
      String code = c.text("einheit_kuerzel");
      RentalUnitDetails existing = null;
      if (propertyCode == null) {
        c.error("liegenschaft_kuerzel", "Pflichtfeld");
      } else if (!propertyRows.containsKey(key(propertyCode))) {
        Optional<PropertySummary> property = properties.findByCode(propertyCode);
        if (property.isEmpty() && propertiesKnown) {
          c.error(
              "liegenschaft_kuerzel",
              "Die Liegenschaft „"
                  + propertyCode
                  + "“ gibt es weder in liegenschaften.csv noch im Bestand.");
        }
        if (property.isPresent() && code != null) {
          existing =
              rentalUnits
                  .findByCode(property.get().id(), code)
                  .flatMap(u -> rentalUnits.findDetails(u.id()))
                  .orElse(null);
        }
      } else if (code != null) {
        // the property is in the upload; if it exists already, so may the unit
        existing =
            properties
                .findByCode(propertyCode)
                .flatMap(p -> rentalUnits.findByCode(p.id(), code))
                .flatMap(u -> rentalUnits.findDetails(u.id()))
                .orElse(null);
      }
      if (propertyCode != null && code != null) {
        Integer earlier = rows.putIfAbsent(key(propertyCode) + "\n" + key(code), row.number());
        if (earlier != null) {
          c.error("einheit_kuerzel", duplicate(code, earlier));
          plan.units.add(new UnitEntry(propertyCode, Entry.duplicate()));
          continue;
        }
      }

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
      RentalUnitData old = existing == null ? null : existing.data();
      RentalUnitData data =
          new RentalUnitData(
              old == null ? code : old.code(),
              type == null ? or(null, old, RentalUnitData::unitType) : unitType,
              or(c.text("lage"), old, RentalUnitData::location),
              orNumber(c.decimal("wohnflaeche_qm"), old, RentalUnitData::livingArea),
              or(null, old, RentalUnitData::meterNumbers),
              or(c.date("vermietbar_ab"), old, RentalUnitData::rentableFrom),
              or(null, old, RentalUnitData::rentableUntil));
      if (old == null) {
        c.required("lage");
      }
      // T-27: "Pflichtfeld bei WOHNUNG"
      String shownType = type != null ? type : old == null ? null : typeName(old.unitType());
      c.validate(
          validator,
          data,
          UNIT_COLUMNS,
          field ->
              field.equals("livingArea") && shownType != null
                  ? "Pflichtfeld bei " + shownType.toUpperCase(Locale.ROOT)
                  : null);
      plan.units.add(
          new UnitEntry(
              propertyCode,
              existing == null
                  ? Entry.created(data)
                  : Entry.existing(existing.id(), existing.version(), data, !data.equals(old))));
    }
  }

  private void checkPersons(CsvTable table, Plan plan) {
    Map<String, Integer> rows = new HashMap<>();
    for (CsvTable.Row row : table.rows()) {
      RowCheck c = new RowCheck(CsvFile.PERSONS, table, row, plan.errors);
      String number = c.text("personennr");
      PersonDetails existing = null;
      if (number == null) {
        // the business key is optional in masterdata, but leases reference persons by it
        c.error("personennr", "Pflichtfeld");
      } else {
        Integer earlier = rows.putIfAbsent(key(number), row.number());
        if (earlier != null) {
          c.error("personennr", duplicate(number, earlier));
          plan.persons.add(Entry.duplicate());
          continue;
        } else {
          existing =
              persons
                  .findByPersonNumber(number)
                  .flatMap(p -> persons.findDetails(p.id()))
                  .orElse(null);
        }
      }
      PersonData old = existing == null ? null : existing.data();
      String[] street = c.streetAndNumber("strasse", false);
      boolean streetGiven = c.text("strasse") != null;
      Boolean directDebit = c.yesNo("lastschrift");
      PersonData data =
          new PersonData(
              old == null ? number : old.personNumber(),
              or(c.text("anrede"), old, PersonData::salutation),
              or(null, old, PersonData::title),
              or(c.text("vorname"), old, PersonData::firstName),
              or(c.text("nachname"), old, PersonData::lastName),
              or(c.date("geburtsdatum"), old, PersonData::birthDate),
              or(c.text("telefon"), old, PersonData::phone),
              or(c.text("mobil"), old, PersonData::mobile),
              or(c.text("email"), old, PersonData::email),
              streetGiven ? street[0] : or(null, old, PersonData::street),
              streetGiven ? street[1] : or(null, old, PersonData::houseNumber),
              or(c.text("plz"), old, PersonData::postalCode),
              or(c.text("ort"), old, PersonData::city),
              or(c.text("iban"), old, PersonData::iban),
              or(c.text("bic"), old, PersonData::bic),
              directDebit != null ? directDebit : old != null && old.directDebitMandate(),
              or(null, old, PersonData::identityVerifiedOn),
              or(null, old, PersonData::identityVerifiedBy));
      if (old == null) {
        c.required("anrede");
        c.required("vorname");
      }
      c.validate(validator, data, PERSON_COLUMNS, field -> null);
      plan.persons.add(
          existing == null
              ? Entry.created(data)
              : Entry.existing(existing.id(), existing.version(), data, !data.equals(old)));
    }
  }

  /** The value of the cell, or the stored one if the cell is empty (decision, point 2). */
  private static <D, T> T or(T cell, D old, Function<D, T> stored) {
    return cell != null || old == null ? cell : stored.apply(old);
  }

  /** Like {@link #or}, but keeps the stored number if it is equal ignoring scale (58,50 = 58,5). */
  private static <D> BigDecimal orNumber(BigDecimal cell, D old, Function<D, BigDecimal> stored) {
    BigDecimal before = old == null ? null : stored.apply(old);
    if (cell == null) {
      return before;
    }
    return before != null && before.compareTo(cell) == 0 ? before : cell;
  }

  /** The CSV name of a unit type, for "Pflichtfeld bei WOHNUNG". */
  private static String typeName(UnitType type) {
    return UNIT_TYPES.entrySet().stream()
        .filter(e -> e.getValue() == type)
        .map(Map.Entry::getKey)
        .sorted()
        .findFirst()
        .orElse(type.name());
  }

  private static String duplicate(String key, int earlierRow) {
    return "„" + key + "“ kommt in Zeile " + earlierRow + " schon vor.";
  }

  /** Business keys are unique ignoring case. */
  static String key(String code) {
    return code.strip().toLowerCase(Locale.ROOT);
  }

  /** By file, row and column as in spec 5.1; whole-file and whole-row errors first. */
  static final Comparator<ImportError> ORDER =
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

  /** A record of the files: new, or an existing one with the version read for the update (F-85). */
  private record Entry<D>(Long id, long version, D data, boolean changed) {
    static <D> Entry<D> created(D data) {
      return new Entry<>(null, 0, data, true);
    }

    /** A row whose key came earlier in the file; it is only counted, never written. */
    static <D> Entry<D> duplicate() {
      return new Entry<>(null, 0, null, true);
    }

    static <D> Entry<D> existing(long id, long version, D data, boolean changed) {
      return new Entry<>(id, version, data, changed);
    }

    boolean isNew() {
      return id == null;
    }
  }

  private record UnitEntry(String propertyCode, Entry<RentalUnitData> entry) {}

  /** What the files contain and what is wrong with them. */
  static final class Plan {
    final List<ImportError> errors = new ArrayList<>();
    final List<Entry<PropertyData>> properties = new ArrayList<>();
    final List<UnitEntry> units = new ArrayList<>();
    final List<Entry<PersonData>> persons = new ArrayList<>();

    /**
     * The unit codes of {@code einheiten.csv} with their property code, as given; rows without
     * either code are left out (they are errors already).
     */
    List<String[]> unitKeys() {
      return units.stream()
          .filter(u -> u.propertyCode() != null)
          .filter(u -> u.entry().data() != null && u.entry().data().code() != null)
          .map(u -> new String[] {u.propertyCode(), u.entry().data().code()})
          .toList();
    }

    /** The property codes of {@code liegenschaften.csv}, lower case. */
    Set<String> propertyCodes() {
      Set<String> codes = new HashSet<>();
      properties.stream()
          .filter(p -> p.data() != null && p.data().code() != null)
          .forEach(p -> codes.add(key(p.data().code())));
      return codes;
    }

    /** The person numbers of {@code personen.csv}, lower case. */
    Set<String> personNumbers() {
      Set<String> numbers = new HashSet<>();
      persons.stream()
          .filter(p -> p.data() != null && p.data().personNumber() != null)
          .forEach(p -> numbers.add(key(p.data().personNumber())));
      return numbers;
    }

    /** Number of records per file name, for the files that were given. */
    void countRows(Map<String, Integer> counts, ImportFiles files) {
      if (files.properties() != null) {
        counts.put(CsvFile.PROPERTIES.fileName(), properties.size());
      }
      if (files.rentalUnits() != null) {
        counts.put(CsvFile.RENTAL_UNITS.fileName(), units.size());
      }
      if (files.persons() != null) {
        counts.put(CsvFile.PERSONS.fileName(), persons.size());
      }
    }

    /** New, updated and unchanged records per file name, for the files that were given. */
    void countChanges(Map<String, CsvImportResult.Changes> counts, ImportFiles files) {
      if (files.properties() != null) {
        counts.put(CsvFile.PROPERTIES.fileName(), changes(properties));
      }
      if (files.rentalUnits() != null) {
        counts.put(
            CsvFile.RENTAL_UNITS.fileName(),
            changes(units.stream().<Entry<?>>map(UnitEntry::entry).toList()));
      }
      if (files.persons() != null) {
        counts.put(CsvFile.PERSONS.fileName(), changes(persons));
      }
    }

    private static CsvImportResult.Changes changes(List<? extends Entry<?>> entries) {
      int created = (int) entries.stream().filter(Entry::isNew).count();
      int updated = (int) entries.stream().filter(e -> !e.isNew() && e.changed()).count();
      return new CsvImportResult.Changes(created, updated, entries.size() - created - updated);
    }

    ImportReport report(boolean imported) {
      List<ImportError> sorted = new ArrayList<>(errors);
      sorted.sort(ORDER);
      List<Entry<?>> all = new ArrayList<>(properties);
      units.forEach(u -> all.add(u.entry()));
      all.addAll(persons);
      int created = (int) all.stream().filter(Entry::isNew).count();
      int updated = (int) all.stream().filter(e -> !e.isNew() && e.changed()).count();
      return new ImportReport(
          sorted,
          properties.size(),
          units.size(),
          persons.size(),
          created,
          updated,
          all.size() - created - updated,
          imported);
    }
  }
}
