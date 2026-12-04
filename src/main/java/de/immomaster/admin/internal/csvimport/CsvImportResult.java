package de.immomaster.admin.internal.csvimport;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of a dry run or an import of the uploaded CSV files (F-83, UC-13).
 *
 * @param errors every error of every file, ordered by file, row and column as in spec 5.1; empty if
 *     the files can be imported
 * @param rows the number of records per file name, for the files that were given, in the order of
 *     spec 5.1
 * @param warnings German hints that do not block the import, e.g. household size 0 (BR-09)
 * @param imported true if the data was written; never for a dry run or with errors
 */
public record CsvImportResult(
    List<ImportError> errors, Map<String, Integer> rows, List<String> warnings, boolean imported) {

  /** Copies the lists and keeps the order of the files. */
  public CsvImportResult {
    errors = List.copyOf(errors);
    rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
    warnings = List.copyOf(warnings);
  }

  /**
   * Returns whether the files are free of errors.
   *
   * @return true if nothing was found
   */
  public boolean valid() {
    return errors.isEmpty();
  }
}
