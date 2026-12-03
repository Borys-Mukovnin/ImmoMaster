package de.immomaster.masterdata.internal;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Version;
import java.time.Instant;
import org.hibernate.envers.Audited;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Common columns of the masterdata tables (spec 2.3): ID, who created and changed the row when, and
 * the version for optimistic locking (F-85).
 */
@MappedSuperclass
@Audited
public abstract class MasterdataEntity {

  private static final String SYSTEM = "system";

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "created_by", length = 100, updatable = false)
  private String createdBy;

  @Column(name = "modified_at")
  private Instant modifiedAt;

  @Column(name = "modified_by", length = 100)
  private String modifiedBy;

  @Version private long version;

  @PrePersist
  void onCreate() {
    createdAt = Instant.now();
    createdBy = currentUser();
  }

  @PreUpdate
  void onUpdate() {
    modifiedAt = Instant.now();
    modifiedBy = currentUser();
  }

  // Same rules as the Envers revision user (admin AuditRevisionListener), so created_by/modified_by
  // and revinfo.username always agree.
  private static String currentUser() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken
        || authentication.getName() == null
        || authentication.getName().isBlank()) {
      return SYSTEM;
    }
    return authentication.getName();
  }

  Long getId() {
    return id;
  }

  long getVersion() {
    return version;
  }
}
