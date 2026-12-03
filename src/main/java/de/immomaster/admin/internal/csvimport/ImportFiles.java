package de.immomaster.admin.internal.csvimport;

/**
 * The uploaded master data files of one import (S-04). Each may be missing (null), e.g. when only
 * persons are imported; references may then point to existing data.
 *
 * @param properties content of {@code liegenschaften.csv}
 * @param rentalUnits content of {@code einheiten.csv}
 * @param persons content of {@code personen.csv}
 */
public record ImportFiles(byte[] properties, byte[] rentalUnits, byte[] persons) {

  /**
   * Returns whether no file was given.
   *
   * @return true if all files are missing
   */
  public boolean isEmpty() {
    return properties == null && rentalUnits == null && persons == null;
  }
}
