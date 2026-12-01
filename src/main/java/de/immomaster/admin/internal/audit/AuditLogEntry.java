package de.immomaster.admin.internal.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One row of the audit log (F-81): logins, releases, exports, deletions beyond the Envers history.
 * Append-only, hence {@link Immutable} and no version.
 */
@Entity
@Immutable
@Table(name = "audit_log")
class AuditLogEntry {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  /** Acting user; null for system actions and for logins of unknown accounts. */
  @Column(name = "app_user_id", updatable = false)
  private Long appUserId;

  @Column(name = "occurred_at", nullable = false, updatable = false)
  private Instant occurredAt;

  @Column(nullable = false, length = 50, updatable = false)
  private String action;

  @Column(name = "object_type", length = 100, updatable = false)
  private String objectType;

  @Column(name = "object_id", length = 100, updatable = false)
  private String objectId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(updatable = false)
  private Map<String, String> details;

  protected AuditLogEntry() {}

  AuditLogEntry(
      Long appUserId,
      Instant occurredAt,
      String action,
      String objectType,
      String objectId,
      Map<String, String> details) {
    this.appUserId = appUserId;
    this.occurredAt = occurredAt;
    this.action = action;
    this.objectType = objectType;
    this.objectId = objectId;
    this.details = details.isEmpty() ? null : Map.copyOf(details);
  }

  Long getId() {
    return id;
  }
}
