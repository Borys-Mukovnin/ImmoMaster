package de.immomaster.admin.internal.csvimport;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the cells of one row by the formats of S-04 (dates TT.MM.JJJJ, decimal comma) and collects
 * the row's errors. Each column is reported once: a cell that can't be read is not reported again
 * by the validation of the record built from it.
 */
final class RowCheck {

  private static final DateTimeFormatter DATE =
      DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT);

  /**
   * Digits with an optional decimal comma (S-04). No thousands separators: "72.500" is rejected
   * rather than read as 72500.
   */
  private static final Pattern NUMBER = Pattern.compile("-?\\d+(,\\d+)?");

  /**
   * Street followed by the house number, e.g. "Hauptstraße 12a" or "Am Markt 12-14" (decision
   * {@code docs/decisions/2026-12-03-admin-csv-import-master-data.md}).
   */
  private static final Pattern STREET_AND_NUMBER =
      Pattern.compile("(.*?\\S)\\s+(\\d+\\s?[a-zA-Z]?(?:\\s?[-/]\\s?\\d+\\s?[a-zA-Z]?)?)");

  private final CsvFile file;
  private final CsvTable table;
  private final CsvTable.Row row;
  private final List<ImportError> errors;
  private final Set<String> reported = new HashSet<>();

  RowCheck(CsvFile file, CsvTable table, CsvTable.Row row, List<ImportError> errors) {
    this.file = file;
    this.table = table;
    this.row = row;
    this.errors = errors;
  }

  int rowNumber() {
    return row.number();
  }

  /** Records an error at a column of this row; a column is reported only once. */
  void error(String column, String cause) {
    if (column == null || reported.add(column)) {
      errors.add(new ImportError(file.fileName(), row.number(), column, cause));
    }
  }

  boolean hasError(String column) {
    return reported.contains(column);
  }

  /** Reports an empty cell of a column that spec 5.1 marks as required. */
  void required(String column) {
    if (text(column) == null) {
      error(column, "Pflichtfeld");
    }
  }

  /** The stripped text, or null if the cell is empty. */
  String text(String column) {
    return table.get(row, column);
  }

  LocalDate date(String column) {
    String value = text(column);
    if (value == null) {
      return null;
    }
    try {
      return LocalDate.parse(value, DATE);
    } catch (DateTimeParseException e) {
      error(column, "Ungültiges Datum „" + value + "“: bitte als TT.MM.JJJJ angeben.");
      return null;
    }
  }

  /** A number with decimal comma; a trailing "%" is allowed for percentages. */
  BigDecimal decimal(String column) {
    String value = text(column);
    if (value == null) {
      return null;
    }
    String number = value.endsWith("%") ? value.substring(0, value.length() - 1).strip() : value;
    if (!NUMBER.matcher(number).matches()) {
      error(column, "Ungültige Zahl „" + value + "“: bitte mit Dezimalkomma angeben, z. B. 58,5.");
      return null;
    }
    return new BigDecimal(number.replace(',', '.'));
  }

  /** "J" or "N"; null if the cell is empty. */
  Boolean yesNo(String column) {
    String value = text(column);
    if (value == null) {
      return null;
    }
    if (value.equalsIgnoreCase("J")) {
      return true;
    }
    if (!value.equalsIgnoreCase("N")) {
      error(column, "Ungültiger Wert „" + value + "“: bitte J oder N angeben.");
    }
    return false;
  }

  /**
   * Splits "Straße Hausnummer" of one CSV column into street and house number.
   *
   * @param numberRequired whether a missing house number is an error
   * @return street and house number (null if there is none); both null if the cell is empty
   */
  String[] streetAndNumber(String column, boolean numberRequired) {
    String value = text(column);
    if (value == null) {
      return new String[2];
    }
    Matcher matcher = STREET_AND_NUMBER.matcher(value);
    if (matcher.matches()) {
      return new String[] {matcher.group(1), matcher.group(2).replaceAll("\\s+", "")};
    }
    if (numberRequired) {
      error(
          column,
          "Die Hausnummer fehlt: bitte als „Straße Hausnummer“ angeben, z. B. „Hauptstraße 12a“.");
    }
    return new String[] {value, null};
  }

  /**
   * Checks a record with the rules of its module (Bean Validation with German messages) and reports
   * each violation at its column. A violation on an empty cell is reported as "Pflichtfeld".
   *
   * @param data the record built from the row
   * @param columns record component → CSV column
   * @param requiredCause cause for an empty cell of a component, if not just "Pflichtfeld"
   */
  <T> void validate(
      Validator validator,
      T data,
      Map<String, String> columns,
      Function<String, String> requiredCause) {
    for (ConstraintViolation<T> violation : validator.validate(data)) {
      String field = field(violation.getPropertyPath());
      String column = field == null ? null : columns.get(field);
      if (column != null && hasError(column)) {
        continue;
      }
      if (column != null && !table.has(column)) {
        // an optional column the row needs, e.g. wohnflaeche_qm for an apartment
        table.reportMissingColumn(column, row.number(), errors);
        continue;
      }
      String cause = violation.getMessage();
      // An empty cell can only violate a "required" rule (@NotNull or a cross-field rule like
      // BR-01); the value rules (@Size, @Positive, ...) don't apply to null.
      if (column != null && text(column) == null) {
        String required = requiredCause.apply(field);
        cause = required == null ? "Pflichtfeld" : required;
      }
      error(column, cause);
    }
  }

  private static String field(Path path) {
    String field = null;
    for (Path.Node node : path) {
      if (node.getName() != null) {
        field = node.getName();
      }
    }
    return field;
  }
}
