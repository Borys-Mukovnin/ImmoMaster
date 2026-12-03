package de.immomaster.settlement.internal;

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
import java.util.Objects;
import org.hibernate.envers.Audited;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Common columns of the settlement tables (spec figure 3: "erstellt_am/von, geaendert_am/von,
 * version"), same pattern as the lease module. {@code @Audited} makes Envers write these columns
 * into the {@code _aud} tables (F-81); the version is excluded by Envers' default.
 */
@MappedSuperclass
@Audited
public abstract class SettlementEntity {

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

  // Same rules as the Envers revision user (admin AuditRevisionListener), so that created_by,
  // modified_by, revinfo.username and the actor of settlement audit events always agree.
  static String currentUser() {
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
   * Checks that an amount is in whole cents, because {@code NUMERIC(14,2)} would round silently;
   * rounding belongs to the code (R-12).
   *
   * @param amount the amount
   * @param name the field name for the error message
   * @return the amount
   * @throws IllegalArgumentException if the amount has more than 2 decimal places
   */
  protected static Money requireCents(Money amount, String name) {
    Objects.requireNonNull(amount, name);
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new IllegalArgumentException(name + " must be rounded to cents: " + amount);
    }
    return amount;
  }

  /**
   * Returns the database ID.
   *
   * @return the ID, null before the first save
   */
  public Long getId() {
    return id;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public Instant getModifiedAt() {
    return modifiedAt;
  }

  public String getModifiedBy() {
    return modifiedBy;
  }

  /**
   * Returns the optimistic-lock version.
   *
   * @return the version
   */
  public long getVersion() {
    return version;
  }
}
