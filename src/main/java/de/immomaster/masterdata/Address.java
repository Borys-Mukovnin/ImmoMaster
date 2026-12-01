package de.immomaster.masterdata;

import java.util.ArrayList;
import java.util.List;

/**
 * Postal address of a property or person (glossary "Anschrift"). Fields may be {@code null} for
 * persons whose address is not recorded (or was anonymized).
 */
public record Address(String street, String houseNumber, String postalCode, String city) {

  /**
   * Address lines for a letter's address block: "street houseNumber" and "postalCode city". Lines
   * without content are left out.
   */
  public List<String> lines() {
    List<String> lines = new ArrayList<>(2);
    addIfPresent(lines, join(street, houseNumber));
    addIfPresent(lines, join(postalCode, city));
    return List.copyOf(lines);
  }

  private static String join(String... parts) {
    StringBuilder result = new StringBuilder();
    for (String part : parts) {
      if (part != null && !part.isBlank()) {
        if (!result.isEmpty()) {
          result.append(' ');
        }
        result.append(part.strip());
      }
    }
    return result.toString();
  }

  private static void addIfPresent(List<String> lines, String line) {
    if (!line.isEmpty()) {
      lines.add(line);
    }
  }
}
