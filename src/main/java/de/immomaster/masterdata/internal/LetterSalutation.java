package de.immomaster.masterdata.internal;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Builds the salutation of letters (F-04, T-13, T-19). See {@code
 * docs/decisions/2026-12-03-masterdata-letter-salutation.md} for the neutral form.
 */
final class LetterSalutation {

  private LetterSalutation() {}

  /** The salutation for these persons in this order, ending with a comma. */
  static String of(List<Person> persons) {
    String text =
        persons.stream().map(LetterSalutation::greeting).collect(Collectors.joining(", ")) + ",";
    return text.substring(0, 1).toUpperCase(Locale.GERMAN) + text.substring(1);
  }

  private static String greeting(Person person) {
    String salutation = person.getSalutation() == null ? "" : person.getSalutation().strip();
    return switch (salutation.toLowerCase(Locale.GERMAN)) {
      case "frau" -> "sehr geehrte Frau " + person.titleAndLastName();
      case "herr" -> "sehr geehrter Herr " + person.titleAndLastName();
      default -> "guten Tag " + person.displayName();
    };
  }
}
