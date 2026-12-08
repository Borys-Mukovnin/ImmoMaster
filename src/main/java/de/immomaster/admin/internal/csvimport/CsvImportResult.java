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
 * @param changes per file name of {@link #rows}: how many records are new, updated and unchanged
 *     (decision 2026-12-03-admin-csv-import-master-data, point 2); leases and conditions are always
 *     new
 * @param warnings German hints that do not block the import, e.g. household size 0 (BR-09)
 * @param imported true if the data was written; never for a dry run or with errors
 */
public record CsvImportResult(
    List<ImportError> errors,
    Map<String, Integer> rows,
    Map<String, Changes> changes,
    List<String> warnings,
    boolean imported) {

  /** Copies the lists and keeps the order of the files. */
  public CsvImportResult {
    errors = List.copyOf(errors);
    rows = Collections.unmodifiableMap(new LinkedHashMap<>(rows));
    changes = Collections.unmodifiableMap(new LinkedHashMap<>(changes));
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

  /**
   * What the records of one file do to the stored data.
   *
   * @param created records that are new
   * @param updated existing records with at least one changed value
   * @param unchanged existing records that stay as they are and are not written
   */
  public record Changes(int created, int updated, int unchanged) {}
}
