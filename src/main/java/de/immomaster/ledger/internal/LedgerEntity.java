package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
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
 * Common columns of the ledger tables (spec figure 3: created/modified at/by, version). Audited so
 * Envers writes the audit columns into the {@code *_aud} tables (F-81).
 */
@MappedSuperclass
@Audited
public abstract class LedgerEntity {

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

  /** Optimistic locking (F-85). */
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

  // Same rules as the Envers revision user (admin AuditRevisionListener); the scheduler is
  // "system".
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

  /**
   * Rejects amounts with more than two decimals: the column is {@code NUMERIC(14,2)} and PostgreSQL
   * would round silently, bypassing the explicit rounding of R-12.
   */
  static Money requireCents(Money amount) {
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new IllegalArgumentException("Amount must be rounded to cents: " + amount);
    }
    return amount;
  }

  public Long getId() {
    return id;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public long getVersion() {
    return version;
  }
}
