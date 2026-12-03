package de.immomaster.admin.internal.csvimport;

import java.util.Objects;

/**
 * One entry of the error log of the CSV import (F-83, S-04): file, row, column and cause.
 *
 * @param file the file name, e.g. {@code einheiten.csv}
 * @param row the row in the file, the header being row 1; null for an error of the whole file
 * @param column the column as in the header, e.g. {@code wohnflaeche_qm}; null for an error of the
 *     whole row or file
 * @param cause German cause, e.g. "Pflichtfeld bei WOHNUNG"
 */
public record ImportError(String file, Integer row, String column, String cause) {

  /** Validates the entry. */
  public ImportError {
    Objects.requireNonNull(file, "file");
    Objects.requireNonNull(cause, "cause");
  }

  /**
   * Returns the entry as shown in the log (T-27).
   *
   * @return e.g. "einheiten.csv, Zeile 5, wohnflaeche_qm: Pflichtfeld bei WOHNUNG"
   */
  public String text() {
    StringBuilder text = new StringBuilder(file);
    if (row != null) {
      text.append(", Zeile ").append(row);
    }
    if (column != null) {
      text.append(", ").append(column);
    }
    return text.append(": ").append(cause).toString();
  }
}
