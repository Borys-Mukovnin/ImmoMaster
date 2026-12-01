package de.immomaster.masterdata;

import java.util.List;

/**
 * Read-only view of a person (F-04) for other modules, e.g. lease party selection. Contains no
 * contact or bank data (data minimisation, 3.6).
 *
 * @param displayName title, first and last name, e.g. "Dr. Cécile Mieter14a"
 * @param addressBlock lines of the person's address block: name line with salutation, street line,
 *     postal code and city line; empty lines are left out
 * @param anonymized {@code true} after the deletion run anonymized the person (F-82)
 */
public record PersonSummary(
    Long id, String displayName, List<String> addressBlock, boolean anonymized) {

  public PersonSummary {
    addressBlock = List.copyOf(addressBlock);
  }
}
