package de.immomaster.common.audit;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * An entry for the audit log beyond Envers (F-81): logins, releases, exports, deletions. Any module
 * publishes it with {@code ApplicationEventPublisher}; admin listens and stores it in {@code
 * audit_log}.
 *
 * <p>The actor is part of the event because listeners run after commit without the user's security
 * context.
 *
 * @param action what happened, upper snake case, max. 50 characters, e.g. {@code
 *     "SETTLEMENT_RELEASED"}
 * @param objectType the affected object type, e.g. {@code "Settlement"}; may be null
 * @param objectId the affected object's ID or business key; may be null
 * @param actor login of the acting user; null for system actions (scheduler)
 * @param occurredAt when it happened
 * @param details additional key/value information (no null keys or values), never personal data
 *     beyond what is needed
 */
public record AuditEvent(
    String action,
    String objectType,
    String objectId,
    String actor,
    Instant occurredAt,
    Map<String, String> details) {

  /** Maximum length of {@link #action()} ({@code audit_log.action VARCHAR(50)}). */
  public static final int MAX_ACTION_LENGTH = 50;

  /**
   * Validates the event and copies the details.
   *
   * @throws IllegalArgumentException if the action is blank or too long
   */
  public AuditEvent {
    if (action == null || action.isBlank() || action.length() > MAX_ACTION_LENGTH) {
      throw new IllegalArgumentException(
          "action must have 1 to " + MAX_ACTION_LENGTH + " characters: " + action);
    }
    Objects.requireNonNull(occurredAt, "occurredAt");
    details = details == null ? Map.of() : Map.copyOf(details);
  }

  /**
   * Creates an event that happens now, without details.
   *
   * @param action what happened, e.g. {@code "SETTLEMENT_RELEASED"}
   * @param objectType the affected object type; may be null
   * @param objectId the affected object's ID; may be null
   * @param actor login of the acting user; null for system actions
   * @return the event
   */
  public static AuditEvent of(String action, String objectType, Object objectId, String actor) {
    return new AuditEvent(
        action,
        objectType,
        objectId == null ? null : objectId.toString(),
        actor,
        Instant.now(),
        Map.of());
  }

  /**
   * Returns a copy with additional details.
   *
   * @param moreDetails details to add (overwriting equal keys)
   * @return the new event
   */
  public AuditEvent withDetails(Map<String, String> moreDetails) {
    Map<String, String> merged = new HashMap<>(details);
    merged.putAll(moreDetails);
    return new AuditEvent(action, objectType, objectId, actor, occurredAt, merged);
  }
}
