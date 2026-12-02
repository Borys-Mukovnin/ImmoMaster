package de.immomaster.reporting;

import java.util.Objects;

/**
 * An open alert (F-64, figure 7): a banner with title, text and a link to where it can be handled.
 *
 * @param level the level (E-23)
 * @param type technical type of the alert source, e.g. {@code LEASE_END}
 * @param title German title, e.g. "Vertragsende in 45 Tagen"
 * @param message German text with the details
 * @param propertyId the property it belongs to, {@code null} if it belongs to none (e.g. an
 *     unassigned payment)
 * @param link relative link to the page where it is handled, {@code null} if there is none
 */
public record Alert(
    AlertLevel level, String type, String title, String message, Long propertyId, String link) {

  public Alert {
    Objects.requireNonNull(level, "level");
    requireText(type, "type");
    requireText(title, "title");
    requireText(message, "message");
  }

  private static void requireText(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
