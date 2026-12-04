package de.immomaster.admin.internal.csvimport;

/**
 * The files of one upload to the CSV import (S-04, spec 5.1). Each may be missing (null); a lease
 * may reference master data that exists already.
 *
 * @param properties content of {@code liegenschaften.csv}
 * @param rentalUnits content of {@code einheiten.csv}
 * @param persons content of {@code personen.csv}
 * @param leases content of {@code vertraege.csv}
 * @param conditions content of {@code konditionen.csv}
 */
public record UploadedFiles(
    byte[] properties, byte[] rentalUnits, byte[] persons, byte[] leases, byte[] conditions)
    implements java.io.Serializable {

  /**
   * Returns whether no file was given.
   *
   * @return true if all files are missing
   */
  public boolean isEmpty() {
    return masterData().isEmpty() && leases == null && conditions == null;
  }

  /** The master data part, checked and written by {@link MasterDataImportService}. */
  ImportFiles masterData() {
    return new ImportFiles(properties, rentalUnits, persons);
  }
}
