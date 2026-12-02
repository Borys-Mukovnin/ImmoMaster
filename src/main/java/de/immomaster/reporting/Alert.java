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
 * @param link link inside the application (starting with {@code /}) to the page where it is
 *     handled, {@code null} if there is none
 * @param linkText German text of the link as in figure 7, e.g. "Zum Mietkonto ›"; required with a
 *     link
 */
public record Alert(
    AlertLevel level,
    String type,
    String title,
    String message,
    Long propertyId,
    String link,
    String linkText) {

  public Alert {
    Objects.requireNonNull(level, "level");
    requireText(type, "type");
    requireText(title, "title");
    requireText(message, "message");
    if (link != null) {
      if (!link.startsWith("/") || link.startsWith("//")) {
        throw new IllegalArgumentException("link must be a path inside the application: " + link);
      }
      requireText(linkText, "linkText");
    }
  }

  /** An alert without a link. */
  public static Alert withoutLink(
      AlertLevel level, String type, String title, String message, Long propertyId) {
    return new Alert(level, type, title, message, propertyId, null, null);
  }

  private static void requireText(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
  }
}
