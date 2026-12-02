package de.immomaster.settlement.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.envers.Audited;

/**
 * Common columns of the settlement tables: identity ID, optimistic-lock version (F-85) and change
 * timestamps. The acting user is recorded by the Envers revision (F-81). {@code @Audited} here
 * makes Envers write the inherited timestamps into the {@code _aud} tables.
 */
@MappedSuperclass
@Audited
public abstract class SettlementEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Version private long version;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "modified_at")
  private Instant modifiedAt;

  /**
   * Returns the database ID.
   *
   * @return the ID, null before the first save
   */
  public Long getId() {
    return id;
  }

  /**
   * Returns the optimistic-lock version.
   *
   * @return the version
   */
  public long getVersion() {
    return version;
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
}
