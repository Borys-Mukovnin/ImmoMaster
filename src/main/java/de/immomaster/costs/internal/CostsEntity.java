package de.immomaster.costs.internal;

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
 * Common columns of all costs tables: identity ID, optimistic-lock version (F-85) and change
 * timestamps. Who changed a record is recorded by the Envers revision (F-81), so {@code
 * created_by}/{@code modified_by} are not mapped yet.
 *
 * <p>{@code @Audited} here makes Envers write the inherited timestamps into the {@code _aud} tables
 * of audited subclasses; subclasses without {@code @Audited} stay unaudited.
 */
@MappedSuperclass
@Audited
public abstract class CostsEntity {

  /**
   * Checks that an amount is booked in whole cents. The columns are {@code NUMERIC(14,2)}, so
   * PostgreSQL would otherwise round silently; rounding belongs to the code (R-12).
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
   * Checks that an amount is booked in whole cents and not negative (BR-09).
   *
   * @param amount the amount
   * @param name the field name for the error message
   * @return the amount
   * @throws IllegalArgumentException if the amount is negative or not in whole cents
   */
  protected static Money requireNonNegativeCents(Money amount, String name) {
    requireCents(amount, name);
    if (amount.isNegative()) {
      throw new IllegalArgumentException(name + " must not be negative: " + amount);
    }
    return amount;
  }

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
}
