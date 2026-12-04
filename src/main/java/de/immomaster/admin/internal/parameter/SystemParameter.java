package de.immomaster.admin.internal.parameter;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * System parameter (F-84). Parameters are created by migrations only; the administrator changes the
 * value.
 */
@Entity
@Table(name = "system_parameter")
class SystemParameter {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "param_key", nullable = false, length = 100, updatable = false)
  private String key;

  @Column(name = "param_value", nullable = false)
  private String value;

  @Column(name = "description", length = 1000, updatable = false)
  private String description;

  @Column(name = "modified_at")
  private Instant modifiedAt;

  @Column(name = "modified_by", length = 100)
  private String modifiedBy;

  /** Optimistic locking (F-85). */
  @Version private long version;

  protected SystemParameter() {}

  void changeValue(String newValue, Instant now, String user) {
    this.value = newValue;
    this.modifiedAt = now;
    this.modifiedBy = user;
  }

  String getKey() {
    return key;
  }

  String getValue() {
    return value;
  }

  String getDescription() {
    return description;
  }

  long getVersion() {
    return version;
  }
}
