package de.immomaster.admin.internal.csvimport;

import java.util.List;

/**
 * Result of a dry run or an import of the master data files (F-83).
 *
 * @param errors every error of every file, ordered by file, row and column (as in spec 5.1), errors
 *     of the whole file or row first; empty if the files can be imported
 * @param properties the number of properties in the files
 * @param rentalUnits the number of rental units in the files
 * @param persons the number of persons in the files
 * @param created the records that are new (all files)
 * @param updated the existing records the files change
 * @param unchanged the existing records the files leave as they are
 * @param imported true if the data was written; never for a dry run or with errors
 */
public record ImportReport(
    List<ImportError> errors,
    int properties,
    int rentalUnits,
    int persons,
    int created,
    int updated,
    int unchanged,
    boolean imported) {

  /** Copies the errors. */
  public ImportReport {
    errors = List.copyOf(errors);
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
