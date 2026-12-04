package de.immomaster.settlement;

import java.util.Objects;

/**
 * A stored settlement letter (F-45) as PDF.
 *
 * @param leaseId the party's lease
 * @param version the release number the letter belongs to (F-46)
 * @param fileName the download name, e.g. "Betriebskostenabrechnung 2025 V-2025-783 V1.pdf"; it
 *     contains no names of persons
 * @param content the PDF bytes
 */
public record SettlementLetter(long leaseId, int version, String fileName, byte[] content) {

  /** Checks for nulls. */
  public SettlementLetter {
    Objects.requireNonNull(fileName, "fileName");
    Objects.requireNonNull(content, "content");
  }
}
