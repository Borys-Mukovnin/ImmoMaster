package de.immomaster.masterdata;

import java.util.List;

/**
 * The generated address and salutation of a letter to one or several persons (F-04, E-18, T-19).
 *
 * @param addressBlock all names in one line, e.g. "Frau Cécile Mieter14a, Herr Damiano Mieter14b",
 *     then street and city of the first person with a complete address. Only the names if no
 *     address is recorded
 * @param letterSalutation e.g. "Sehr geehrte Frau Mieter14a, sehr geehrter Herr Mieter14b,"
 */
public record LetterRecipient(List<String> addressBlock, String letterSalutation) {

  public LetterRecipient {
    addressBlock = List.copyOf(addressBlock);
  }
}
