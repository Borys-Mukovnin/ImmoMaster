package de.immomaster.settlement;

import java.util.Objects;

/**
 * One line of the pre-check checklist (F-41).
 *
 * @param check the check the line belongs to
 * @param status OK, warning or error
 * @param message German text for the user
 * @param correctionLink the page where the data can be corrected (UC-10 4a), or null if there is
 *     none
 * @param key stable identifier of the line, e.g. {@code INVOICES:42} for cost item 42. For a
 *     warning it is the key the user confirms ({@link PrecheckService#confirmWarnings}).
 */
public record PrecheckItem(
    PrecheckCheck check, PrecheckStatus status, String message, String correctionLink, String key) {

  /**
   * Validates the item.
   *
   * @throws NullPointerException if a component other than the link is null
   */
  public PrecheckItem {
    Objects.requireNonNull(check, "check");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(message, "message");
    Objects.requireNonNull(key, "key");
  }
}
