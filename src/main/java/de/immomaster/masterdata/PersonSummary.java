package de.immomaster.masterdata;

import java.util.List;

/**
 * Read-only view of a person (F-04) for other modules, e.g. lease party selection. Contains no
 * contact or bank data (data minimisation, 3.6).
 *
 * @param displayName title, first and last name, e.g. "Dr. Cécile Mieter14a"
 * @param nameLine salutation and display name for an address block, e.g. "Frau Cécile Mieter14a".
 *     Letters to several persons join their name lines (E-18, T-19)
 * @param address postal address; its fields are {@code null} if not recorded
 * @param addressBlock the person's own address block: {@code nameLine}, then {@link
 *     Address#lines()}
 * @param anonymized {@code true} after the deletion run anonymized the person (F-82)
 */
public record PersonSummary(
    Long id,
    String displayName,
    String nameLine,
    Address address,
    List<String> addressBlock,
    boolean anonymized) {

  public PersonSummary {
    addressBlock = List.copyOf(addressBlock);
  }
}
