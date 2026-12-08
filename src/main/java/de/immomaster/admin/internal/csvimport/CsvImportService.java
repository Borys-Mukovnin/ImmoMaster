package de.immomaster.admin.internal.csvimport;

import static de.immomaster.admin.internal.csvimport.MasterDataImportService.key;

import de.immomaster.admin.internal.csvimport.MasterDataImportService.Plan;
import de.immomaster.common.Money;
import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.lease.ConditionPeriodData;
import de.immomaster.lease.LeaseImportData;
import de.immomaster.lease.LeaseImportException;
import de.immomaster.lease.LeaseImportField;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.LeaseUnitData;
import de.immomaster.lease.LeaseWriteService;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.RentComponentType;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

/**
 * CSV import of all files of S-04 except {@code zahlungen.csv} (F-83, UC-13): master data through
 * {@link MasterDataImportService}, leases and condition periods through lease's import API.
 *
 * <p>The dry run runs the real import in a transaction of its own and always rolls it back, so the
 * lease rules see the master data and the leases of the same upload: BR-02 to BR-04 and BR-09 are
 * checked across files, e.g. two imported leases on the same unit (decision {@code
 * docs/decisions/2026-12-04-admin-csv-import-leases.md}). The import repeats all checks and writes
 * only if no file has an error, all files in one transaction.
 *
 * <p>The files hold personal data: they are only read here, never logged or stored.
 */
@Service
public class CsvImportService {

  private static final Map<String, LeaseType> LEASE_TYPES =
      Map.of(
          "WOHNRAUM", LeaseType.RESIDENTIAL,
          "GARAGE", LeaseType.GARAGE_PARKING,
          "STELLPLATZ", LeaseType.GARAGE_PARKING,
          "GARAGE/STELLPLATZ", LeaseType.GARAGE_PARKING);

  private static final Map<String, RentComponentType> PREPAYMENT_COLUMNS =
      Map.of(
          "vz_betriebskosten", RentComponentType.PREPAYMENT_OPERATING,
          "vz_heizkosten", RentComponentType.PREPAYMENT_HEATING,
          "vz_hausstrom_wasser", RentComponentType.PREPAYMENT_UTILITIES);

  private static final Map<LeaseImportField, String> LEASE_COLUMNS =
      Map.of(
          LeaseImportField.LEASE_NUMBER, "vertragsnr",
          LeaseImportField.LEASE_TYPE, "vertragsart",
          LeaseImportField.START_DATE, "beginn",
          LeaseImportField.END_DATE, "ende",
          LeaseImportField.NOTICE_PERIOD, "kuendigungsfrist_monate",
          LeaseImportField.PARTIES, "parteien",
          LeaseImportField.LEASE_UNITS, "einheiten");

  private static final Map<LeaseImportField, String> CONDITION_COLUMNS =
      Map.of(
          LeaseImportField.VALID_FROM, "gueltig_ab",
          LeaseImportField.HOUSEHOLD_SIZE, "personen_haushalt",
          LeaseImportField.BASE_RENT, "kaltmiete",
          LeaseImportField.ADDITIONAL_RENT, "zusatzmiete",
          LeaseImportField.PREPAYMENTS, "vz_betriebskosten");

  private static final Pattern WHOLE_NUMBER = Pattern.compile("\\d{1,4}");

  private final MasterDataImportService masterData;
  private final LeaseWriteService leaseWrites;
  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final PersonService persons;
  private final ApplicationEventPublisher events;
  private final WriteBatches batches;

  CsvImportService(
      MasterDataImportService masterData,
      LeaseWriteService leaseWrites,
      PropertyService properties,
      RentalUnitService rentalUnits,
      PersonService persons,
      ApplicationEventPublisher events,
      WriteBatches batches) {
    this.masterData = masterData;
    this.leaseWrites = leaseWrites;
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.events = events;
    this.batches = batches;
  }

  /**
   * Checks the files completely (Probelauf, UC-13): formats, references and the lease rules across
   * all files. Runs in a transaction of its own that is always rolled back, so nothing is written
   * even if the caller has a transaction.
   *
   * @param files the uploaded files; at least one
   * @return every error with file, row, column and cause, the number of records per file, and
   *     warnings
   * @throws BusinessException if no file is given
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  @PreAuthorize("hasRole('ADMIN')")
  public CsvImportResult dryRun(UploadedFiles files) {
    try {
      return run(files, false);
    } finally {
      TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
    }
  }

  /**
   * Checks the files like {@link #dryRun} again and, only if no file has an error, imports all of
   * them in one transaction (all or nothing). An audit entry records the number of records per
   * file, without personal data (F-81).
   *
   * @param files the uploaded files; at least one
   * @param actor login of the administrator
   * @return the errors if nothing was imported, otherwise the numbers of records
   * @throws BusinessException if no file is given, or if a write fails; then nothing is imported
   */
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public CsvImportResult importFiles(UploadedFiles files, String actor) {
    CsvImportResult result = run(files, true);
    if (!result.valid()) {
      TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
      return result;
    }
    Map<String, String> details = new LinkedHashMap<>();
    result.rows().forEach((file, count) -> details.put(file, Integer.toString(count)));
    events.publishEvent(
        new AuditEvent("CSV_IMPORT", "CsvImport", null, actor, Instant.now(), details));
    return result;
  }

  private CsvImportResult run(UploadedFiles files, boolean importing) {
    if (files == null || files.isEmpty()) {
      throw new BusinessException("Bitte mindestens eine Datei auswählen.");
    }
    List<ImportError> errors = new ArrayList<>();
    Map<String, Integer> rows = new LinkedHashMap<>();
    Map<String, CsvImportResult.Changes> changes = new LinkedHashMap<>();
    List<String> warnings = new ArrayList<>();

    ImportFiles master = files.masterData();
    Plan plan = null;
    if (!master.isEmpty()) {
      plan = masterData.check(master);
      errors.addAll(plan.errors);
      plan.countRows(rows, master);
      plan.countChanges(changes, master);
      if (plan.errors.isEmpty()) {
        // also in the dry run: the lease rules need the units and persons of the upload
        masterData.write(plan);
      }
    }
    boolean masterDataWritten = plan == null || plan.errors.isEmpty();

    if (files.leases() == null) {
      if (files.conditions() != null) {
        errors.add(
            new ImportError(
                CsvFile.CONDITIONS.fileName(),
                null,
                null,
                "konditionen.csv kann nur zusammen mit vertraege.csv importiert werden."));
      }
    } else {
      LeaseCheck check = new LeaseCheck(errors, plan, masterDataWritten);
      check.read(files);
      rows.put(CsvFile.LEASES.fileName(), check.leaseRows);
      // the import never updates a lease: an existing lease number is an error
      changes.put(CsvFile.LEASES.fileName(), new CsvImportResult.Changes(check.leaseRows, 0, 0));
      if (files.conditions() != null) {
        rows.put(CsvFile.CONDITIONS.fileName(), check.conditionRows);
        changes.put(
            CsvFile.CONDITIONS.fileName(), new CsvImportResult.Changes(check.conditionRows, 0, 0));
      }
      if (masterDataWritten) {
        check.importLeases(warnings);
      } else {
        warnings.add(
            "Verträge und Konditionen wurden nur auf Format und Verweise geprüft. Die Vertragsregeln"
                + " (z. B. Überschneidungen bei der Belegung) werden geprüft, sobald die Stammdaten"
                + " fehlerfrei sind.");
      }
    }

    List<ImportError> sorted = new ArrayList<>(errors);
    sorted.sort(MasterDataImportService.ORDER);
    return new CsvImportResult(sorted, rows, changes, warnings, importing && sorted.isEmpty());
  }

  /** A lease of {@code vertraege.csv} with its condition periods. */
  private static final class LeaseRow {
    final int row;
    final String number;
    LeaseType type;
    LocalDate start;
    LocalDate end;
    Integer noticeMonths;
    final List<LeasePartyData> parties = new ArrayList<>();
    final List<LeaseUnitData> units = new ArrayList<>();

    /** Unit code (lower case) → rental unit ID, for the additional rent of the conditions. */
    final Map<String, Long> unitIds = new HashMap<>();

    final List<ConditionRow> conditions = new ArrayList<>();
    boolean valid = true;

    LeaseRow(int row, String number) {
      this.row = row;
      this.number = number;
    }
  }

  /** A condition period of {@code konditionen.csv}. */
  private static final class ConditionRow {
    final int row;
    LocalDate validFrom;
    Integer householdSize;
    Money baseRent;

    /** Unit code as given → amount; resolved against the lease's units. */
    final Map<String, Money> additionalRent = new LinkedHashMap<>();

    final Map<RentComponentType, Money> prepayments = new EnumMap<>(RentComponentType.class);
    boolean valid = true;

    ConditionRow(int row) {
      this.row = row;
    }
  }

  /**
   * A rental unit a code may refer to.
   *
   * @param propertyKey the property's identity: {@code id:<id>} if stored, else {@code code:<code>}
   * @param property the property's name, for messages
   * @param id the unit's ID; null while the unit is only in the unwritten upload
   */
  private record UnitRef(String propertyKey, String property, Long id) {}

  /** Reads and checks the lease files, then imports the leases through lease's API. */
  private final class LeaseCheck {
    final List<ImportError> errors;
    final Plan plan;
    final boolean masterDataWritten;
    final List<LeaseRow> leases = new ArrayList<>();
    final Map<String, LeaseRow> byNumber = new HashMap<>();
    int leaseRows;
    int conditionRows;
    private Map<String, List<UnitRef>> unitIndex;
    private final Map<String, Optional<Long>> personIds = new HashMap<>();
    private final Set<String> uploadedPersons;
    private final Set<String> uploadedProperties;

    LeaseCheck(List<ImportError> errors, Plan plan, boolean masterDataWritten) {
      this.errors = errors;
      this.plan = plan;
      this.masterDataWritten = masterDataWritten;
      this.uploadedPersons = plan == null ? Set.of() : plan.personNumbers();
      this.uploadedProperties = plan == null ? Set.of() : plan.propertyCodes();
    }

    void read(UploadedFiles files) {
      CsvTable leaseTable = CsvTable.read(CsvFile.LEASES, files.leases(), errors);
      if (leaseTable != null) {
        leaseRows = leaseTable.rows().size();
        for (CsvTable.Row row : leaseTable.rows()) {
          readLease(new RowCheck(CsvFile.LEASES, leaseTable, row, errors), row.number());
        }
      }
      if (files.conditions() != null) {
        CsvTable conditionTable = CsvTable.read(CsvFile.CONDITIONS, files.conditions(), errors);
        if (conditionTable != null) {
          conditionRows = conditionTable.rows().size();
          Map<String, Integer> seen = new HashMap<>();
          for (CsvTable.Row row : conditionTable.rows()) {
            readCondition(
                new RowCheck(CsvFile.CONDITIONS, conditionTable, row, errors), row.number(), seen);
          }
        } else {
          // without readable conditions no lease can be checked against BR-04
          leases.forEach(l -> l.valid = false);
        }
      }
    }

    private void readLease(RowCheck c, int rowNumber) {
      int before = errors.size();
      String number = c.text("vertragsnr");
      if (number == null) {
        c.error("vertragsnr", "Pflichtfeld");
      } else if (byNumber.containsKey(key(number))) {
        c.error(
            "vertragsnr",
            "„" + number + "“ kommt in Zeile " + byNumber.get(key(number)).row + " schon vor.");
        return;
      }
      LeaseRow lease = new LeaseRow(rowNumber, number);
      String type = c.text("vertragsart");
      if (type == null) {
        c.error("vertragsart", "Pflichtfeld");
      } else {
        lease.type = LEASE_TYPES.get(type.toUpperCase(Locale.ROOT).replace(" ", ""));
        if (lease.type == null) {
          c.error(
              "vertragsart",
              "Unbekannte Vertragsart „"
                  + type
                  + "“: erlaubt sind WOHNRAUM, GARAGE, STELLPLATZ, GARAGE/STELLPLATZ.");
        }
      }
      lease.start = c.date("beginn");
      if (lease.start == null) {
        c.required("beginn");
      }
      lease.end = c.date("ende");
      lease.noticeMonths = wholeNumber(c, "kuendigungsfrist_monate");
      readParties(c, lease);
      readUnits(c, lease);
      lease.valid = errors.size() == before;
      leases.add(lease);
      if (number != null) {
        byNumber.put(key(number), lease);
      }
    }

    private void readParties(RowCheck c, LeaseRow lease) {
      String cell = c.text("parteien");
      if (cell == null) {
        c.error("parteien", "Pflichtfeld");
        return;
      }
      Set<String> seen = new HashSet<>();
      for (String part : cell.split("\\|", -1)) {
        String number = part.strip();
        if (number.isEmpty()) {
          c.error("parteien", "Leerer Eintrag: Personennummern bitte mit | trennen, z. B. P1|P2.");
          return;
        }
        if (!seen.add(key(number))) {
          c.error("parteien", "Die Person „" + number + "“ ist doppelt angegeben.");
          return;
        }
        Optional<Long> id = personId(number);
        if (id == null) {
          c.error(
              "parteien",
              "Die Person „" + number + "“ gibt es weder in personen.csv noch im Bestand.");
          return;
        }
        // the first person is the main tenant, the others co-tenants
        lease.parties.add(
            new LeasePartyData(
                id.orElse(null),
                lease.parties.isEmpty() ? PartyRole.MAIN_TENANT : PartyRole.CO_TENANT));
      }
    }

    private void readUnits(RowCheck c, LeaseRow lease) {
      // optional: the property of the unit codes, for codes like W1 that many properties use
      String propertyCode = c.text("liegenschaft_kuerzel");
      String propertyKey = null;
      if (propertyCode != null) {
        propertyKey = propertyKey(propertyCode);
        if (propertyKey == null) {
          c.error(
              "liegenschaft_kuerzel",
              "Die Liegenschaft „"
                  + propertyCode
                  + "“ gibt es weder in liegenschaften.csv noch im Bestand.");
          return;
        }
      }
      String cell = c.text("einheiten");
      if (cell == null) {
        c.error("einheiten", "Pflichtfeld");
        return;
      }
      for (String part : cell.split("\\|", -1)) {
        String[] codeAndShare = part.split(":", -1);
        String code = codeAndShare[0].strip();
        if (code.isEmpty() || codeAndShare.length > 2) {
          c.error(
              "einheiten",
              "Ungültiger Eintrag „"
                  + part.strip()
                  + "“: bitte als Kürzel:Anteil angeben, z. B. W1:1|G3:0,5.");
          return;
        }
        BigDecimal share = null;
        if (codeAndShare.length == 2) {
          share = share(codeAndShare[1].strip());
          if (share == null) {
            c.error(
                "einheiten",
                "Ungültiger Anteil „"
                    + codeAndShare[1].strip()
                    + "“ bei „"
                    + code
                    + "“: bitte als Zahl mit Dezimalkomma angeben, z. B. 0,5 oder 50 %.");
            return;
          }
        }
        if (lease.unitIds.containsKey(key(code))) {
          c.error("einheiten", "Die Einheit „" + code + "“ ist doppelt angegeben.");
          return;
        }
        UnitRef unit = unit(c, code, propertyCode, propertyKey);
        if (unit == null) {
          return;
        }
        lease.unitIds.put(key(code), unit.id());
        lease.units.add(new LeaseUnitData(unit.id(), share, null));
      }
    }

    /**
     * The unit of a code, within the given property if there is one, or null after reporting why
     * there is none or more than one.
     */
    private UnitRef unit(RowCheck c, String code, String propertyCode, String propertyKey) {
      List<UnitRef> candidates = units().getOrDefault(key(code), List.of());
      if (propertyKey != null) {
        candidates = candidates.stream().filter(u -> u.propertyKey().equals(propertyKey)).toList();
        if (candidates.isEmpty()) {
          c.error(
              "einheiten",
              "Die Einheit „"
                  + code
                  + "“ gibt es in der Liegenschaft „"
                  + propertyCode
                  + "“ weder in einheiten.csv noch im Bestand.");
          return null;
        }
      }
      if (candidates.isEmpty()) {
        c.error(
            "einheiten",
            "Die Einheit „" + code + "“ gibt es weder in einheiten.csv noch im Bestand.");
        return null;
      }
      if (candidates.size() > 1) {
        // a list, not a set: two different properties may share a name
        List<String> names = candidates.stream().map(UnitRef::property).sorted().toList();
        c.error(
            "einheiten",
            "Das Kürzel „"
                + code
                + "“ ist nicht eindeutig, es gibt die Einheit in mehreren Liegenschaften ("
                + String.join(", ", names)
                + "). Bitte die Liegenschaft in der Spalte liegenschaft_kuerzel angeben.");
        return null;
      }
      return candidates.get(0);
    }

    /**
     * The key of a property in the unit index ({@code id:} if stored, {@code code:} if only in the
     * unwritten upload), or null if there is no such property.
     */
    private String propertyKey(String propertyCode) {
      Optional<PropertySummary> stored = properties.findByCode(propertyCode);
      if (stored.isPresent()) {
        return "id:" + stored.get().id();
      }
      if (!masterDataWritten && uploadedProperties.contains(key(propertyCode))) {
        return "code:" + key(propertyCode);
      }
      return null;
    }

    /** All rental units by code (lower case), from the database and, if not written, the upload. */
    private Map<String, List<UnitRef>> units() {
      if (unitIndex != null) {
        return unitIndex;
      }
      unitIndex = new HashMap<>();
      // keyed by property identity, not name: property names are not unique, codes are
      Map<String, Set<String>> known = new HashMap<>();
      for (PropertySummary property : properties.findAll()) {
        for (RentalUnitSummary unit : rentalUnits.findByProperty(property.id())) {
          add(unit.code(), "id:" + property.id(), property.name(), unit.id(), known);
        }
      }
      if (!masterDataWritten && plan != null) {
        for (String[] unit : plan.unitKeys()) {
          Optional<PropertySummary> stored = properties.findByCode(unit[0]);
          String propertyKey = stored.map(p -> "id:" + p.id()).orElse("code:" + key(unit[0]));
          String propertyName = stored.map(PropertySummary::name).orElse(unit[0].strip());
          add(unit[1], propertyKey, propertyName, null, known);
        }
      }
      return unitIndex;
    }

    private void add(
        String code, String propertyKey, String property, Long id, Map<String, Set<String>> known) {
      if (known.computeIfAbsent(key(code), k -> new HashSet<>()).add(propertyKey)) {
        unitIndex
            .computeIfAbsent(key(code), k -> new ArrayList<>())
            .add(new UnitRef(propertyKey, property, id));
      }
    }

    /**
     * The person of a number: present with its ID if it is stored, present and empty if it is only
     * in the (unwritten) upload, null if there is none.
     */
    private Optional<Long> personId(String number) {
      return personIds.computeIfAbsent(
          key(number),
          k -> {
            Optional<Long> stored = persons.findByPersonNumber(number).map(PersonSummary::id);
            if (stored.isPresent()) {
              return stored;
            }
            if (!masterDataWritten && uploadedPersons.contains(k)) {
              return Optional.empty();
            }
            return null;
          });
    }

    private void readCondition(RowCheck c, int rowNumber, Map<String, Integer> seen) {
      int before = errors.size();
      ConditionRow condition = new ConditionRow(rowNumber);
      String number = c.text("vertragsnr");
      LeaseRow lease = null;
      if (number == null) {
        c.error("vertragsnr", "Pflichtfeld");
      } else {
        lease = byNumber.get(key(number));
        if (lease == null) {
          c.error("vertragsnr", "Den Vertrag „" + number + "“ gibt es nicht in vertraege.csv.");
        }
      }
      condition.validFrom = c.date("gueltig_ab");
      if (condition.validFrom == null) {
        c.required("gueltig_ab");
      } else if (number != null) {
        Integer earlier = seen.putIfAbsent(key(number) + "\n" + condition.validFrom, rowNumber);
        if (earlier != null) {
          c.error(
              "gueltig_ab",
              "Für diesen Vertrag gibt es in Zeile "
                  + earlier
                  + " schon eine Kondition ab diesem"
                  + " Datum.");
        }
      }
      c.required("personen_haushalt");
      condition.householdSize = wholeNumber(c, "personen_haushalt");
      condition.baseRent = money(c, "kaltmiete");
      if (condition.baseRent == null) {
        c.required("kaltmiete");
      }
      readAdditionalRent(c, condition, lease);
      PREPAYMENT_COLUMNS.forEach((column, type) -> {
        Money amount = money(c, column);
        if (amount != null && amount.isNegative()) {
          // checked here so the error names its own column (BR-09)
          c.error(column, "Die Vorauszahlung darf nicht negativ sein.");
        } else if (amount != null) {
          condition.prepayments.put(type, amount);
        }
      });
      condition.valid = errors.size() == before;
      if (lease != null) {
        lease.conditions.add(condition);
        if (!condition.valid) {
          lease.valid = false;
        }
      }
    }

    private void readAdditionalRent(RowCheck c, ConditionRow condition, LeaseRow lease) {
      String cell = c.text("zusatzmiete");
      if (cell == null) {
        return;
      }
      for (String part : cell.split("\\|", -1)) {
        String[] codeAndAmount = part.split(":", -1);
        if (codeAndAmount.length != 2 || codeAndAmount[0].isBlank()) {
          c.error(
              "zusatzmiete",
              "Ungültiger Eintrag „"
                  + part.strip()
                  + "“: bitte als Kürzel:Betrag angeben, z. B. G3:45,00.");
          return;
        }
        String code = codeAndAmount[0].strip();
        Money amount = parseMoney(codeAndAmount[1].strip());
        if (amount == null) {
          c.error(
              "zusatzmiete",
              "Ungültiger Betrag „" + codeAndAmount[1].strip() + "“ bei „" + code + "“.");
          return;
        }
        if (tooLarge(amount)) {
          c.error(
              "zusatzmiete", tooLargeMessage(codeAndAmount[1].strip()) + " (bei „" + code + "“)");
          return;
        }
        if (lease != null && !lease.unitIds.containsKey(key(code)) && lease.valid) {
          c.error(
              "zusatzmiete",
              "Die Einheit „" + code + "“ gehört nicht zum Vertrag " + lease.number + ".");
          return;
        }
        if (condition.additionalRent.containsKey(key(code))) {
          c.error("zusatzmiete", "Die Einheit „" + code + "“ ist doppelt angegeben.");
          return;
        }
        condition.additionalRent.put(key(code), amount);
      }
    }

    /** Imports the leases without errors, in file order, and maps rejected rules to the files. */
    void importLeases(List<String> warnings) {
      int written = 0;
      for (LeaseRow lease : leases) {
        if (!lease.valid) {
          continue;
        }
        batches.written(++written);
        List<ConditionRow> conditions = new ArrayList<>(lease.conditions);
        conditions.sort(Comparator.comparing(cr -> cr.validFrom));
        List<ConditionPeriodData> periods = new ArrayList<>();
        for (ConditionRow cr : conditions) {
          Map<Long, Money> additional = new LinkedHashMap<>();
          cr.additionalRent.forEach(
              (code, amount) -> additional.put(lease.unitIds.get(key(code)), amount));
          periods.add(
              new ConditionPeriodData(
                  cr.validFrom, cr.householdSize, cr.baseRent, additional, cr.prepayments));
        }
        LeaseImportData data =
            new LeaseImportData(
                lease.number,
                lease.type,
                lease.start,
                lease.end,
                lease.noticeMonths,
                lease.parties,
                lease.units,
                periods);
        try {
          LeaseSaveResult result = leaseWrites.importLease(data);
          result
              .warnings()
              .forEach(w ->
                  warnings.add(
                      CsvFile.LEASES.fileName()
                          + ", Zeile "
                          + lease.row
                          + " ("
                          + lease.number
                          + "): "
                          + w));
        } catch (LeaseImportException e) {
          errors.add(locate(lease, conditions, e));
        } catch (BusinessException e) {
          errors.add(new ImportError(CsvFile.LEASES.fileName(), lease.row, null, e.getMessage()));
        }
      }
    }

    /** File, row and column of a rule the lease breaks. */
    private ImportError locate(
        LeaseRow lease, List<ConditionRow> conditions, LeaseImportException e) {
      String conditionColumn = CONDITION_COLUMNS.get(e.field());
      if (conditionColumn != null) {
        // the period the rule names; without a date (e.g. the first period starts too late,
        // BR-04) the earliest one
        Optional<ConditionRow> row =
            e.conditionValidFrom() == null
                ? conditions.stream().findFirst()
                : conditions.stream()
                    .filter(cr -> cr.validFrom.equals(e.conditionValidFrom()))
                    .findFirst();
        if (row.isPresent()) {
          return new ImportError(
              CsvFile.CONDITIONS.fileName(), row.get().row, conditionColumn, e.getMessage());
        }
        // a lease without any condition period (BR-04): its number has no row in
        // konditionen.csv, so the error points at it
        return new ImportError(
            CsvFile.LEASES.fileName(),
            lease.row,
            conditions.isEmpty() ? LEASE_COLUMNS.get(LeaseImportField.LEASE_NUMBER) : null,
            e.getMessage() + (conditions.isEmpty() ? " (keine Zeile in konditionen.csv)" : ""));
      }
      return new ImportError(
          CsvFile.LEASES.fileName(), lease.row, LEASE_COLUMNS.get(e.field()), e.getMessage());
    }
  }

  /** A whole number like a notice period or household size; null if the cell is empty. */
  private static Integer wholeNumber(RowCheck c, String column) {
    String value = c.text(column);
    if (value == null) {
      return null;
    }
    if (!WHOLE_NUMBER.matcher(value).matches()) {
      c.error(column, "Ungültige Zahl „" + value + "“: bitte eine ganze Zahl angeben.");
      return null;
    }
    return Integer.valueOf(value);
  }

  /** An amount with decimal comma and at most two decimals; null if the cell is empty. */
  private static Money money(RowCheck c, String column) {
    String value = c.text(column);
    if (value == null) {
      return null;
    }
    Money amount = parseMoney(value);
    if (amount == null) {
      c.error(
          column,
          "Ungültiger Betrag „" + value + "“: bitte mit Dezimalkomma angeben, z. B. 512,50.");
    } else if (tooLarge(amount)) {
      c.error(column, tooLargeMessage(value));
      return null;
    }
    return amount;
  }

  private static final Pattern AMOUNT = Pattern.compile("-?\\d+(,\\d{1,2})?");

  /** The largest amount a {@code NUMERIC(14,2)} column holds. */
  private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

  /** True if the amount would not fit the database column; it would fail only on flush. */
  private static boolean tooLarge(Money amount) {
    return amount.abs().amount().compareTo(MAX_AMOUNT) > 0;
  }

  private static String tooLargeMessage(String value) {
    return "Der Betrag „" + value + "“ ist zu groß: höchstens 999999999999,99.";
  }

  private static Money parseMoney(String value) {
    String amount = value.endsWith("€") ? value.substring(0, value.length() - 1).strip() : value;
    if (!AMOUNT.matcher(amount).matches()) {
      return null;
    }
    return Money.of(new BigDecimal(amount.replace(',', '.')));
  }

  private static final Pattern SHARE = Pattern.compile("\\d+(,\\d+)?");

  /** A share as decimal ("0,5") or percentage ("50 %"); null if it can't be read. */
  private static BigDecimal share(String value) {
    boolean percent = value.endsWith("%");
    String number = percent ? value.substring(0, value.length() - 1).strip() : value;
    if (!SHARE.matcher(number).matches()) {
      return null;
    }
    BigDecimal share = new BigDecimal(number.replace(',', '.'));
    return percent ? share.movePointLeft(2) : share;
  }
}
