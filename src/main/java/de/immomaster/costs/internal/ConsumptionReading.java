package de.immomaster.costs.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.envers.RelationTargetAuditMode;
import org.hibernate.type.SqlTypes;

/**
 * Consumption value (Verbrauchswert, F-36) of a lease unit, or of a vacant rental unit when {@code
 * leaseUnitId} is null, for a settlement year and allocation key. Rental and lease unit are
 * referenced by ID only.
 */
@Entity
@Table(name = "consumption_reading")
@Audited
public class ConsumptionReading extends CostsEntity {

  /** Source of manually entered values (CSV import follows in R2, S-05). */
  public static final String SOURCE_MANUAL = "MANUAL";

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "year", nullable = false)
  private Integer year;

  @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "allocation_key_id", nullable = false)
  private AllocationKey allocationKey;

  @Column(name = "rental_unit_id", nullable = false)
  private Long rentalUnitId;

  @Column(name = "lease_unit_id")
  private Long leaseUnitId;

  @Column(name = "reading_value", nullable = false, precision = 24, scale = 10)
  private BigDecimal readingValue;

  @Column(nullable = false, length = 30)
  private String source = SOURCE_MANUAL;

  protected ConsumptionReading() {}

  /**
   * Creates a manually entered reading.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param allocationKey the allocation key (usually WVZ)
   * @param rentalUnitId the rental unit
   * @param leaseUnitId the lease unit, or null for vacancy
   * @param readingValue the value, at least 0
   */
  public ConsumptionReading(
      long propertyId,
      int year,
      AllocationKey allocationKey,
      long rentalUnitId,
      Long leaseUnitId,
      BigDecimal readingValue) {
    this.propertyId = propertyId;
    this.year = year;
    this.allocationKey = Objects.requireNonNull(allocationKey, "allocationKey");
    this.rentalUnitId = rentalUnitId;
    this.leaseUnitId = leaseUnitId;
    setReadingValue(readingValue);
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public int getYear() {
    return year;
  }

  public AllocationKey getAllocationKey() {
    return allocationKey;
  }

  public Long getRentalUnitId() {
    return rentalUnitId;
  }

  public Long getLeaseUnitId() {
    return leaseUnitId;
  }

  public BigDecimal getReadingValue() {
    return readingValue;
  }

  /**
   * Replaces the value.
   *
   * @param readingValue the value, at least 0
   * @throws IllegalArgumentException if the value is null or negative
   */
  public void setReadingValue(BigDecimal readingValue) {
    if (readingValue == null || readingValue.signum() < 0) {
      throw new IllegalArgumentException("reading value must be >= 0: " + readingValue);
    }
    this.readingValue = readingValue;
  }

  public String getSource() {
    return source;
  }
}
