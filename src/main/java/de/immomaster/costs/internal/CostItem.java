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
 * Cost item (Kostenposition, F-31) of a property and settlement year. The property is referenced by
 * ID only (no JPA relation across modules); its invoices are in {@link Invoice}.
 */
@Entity
@Table(name = "cost_item")
@Audited
public class CostItem extends CostsEntity {

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "year", nullable = false)
  private Integer year;

  @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "cost_type_id", nullable = false)
  private CostType costType;

  @Audited(targetAuditMode = RelationTargetAuditMode.NOT_AUDITED)
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "allocation_key_id", nullable = false)
  private AllocationKey allocationKey;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(name = "cost_group", length = 100)
  private String costGroup;

  @Column(length = 200)
  private String contractor;

  @Column(length = 100)
  private String reference;

  @Column(name = "allocation_factor", nullable = false, precision = 12, scale = 6)
  private BigDecimal allocationFactor = BigDecimal.ONE;

  /** Ended for this year: still settled in its year, but not copied into the next year (F-31). */
  @Column(nullable = false)
  private boolean ended;

  protected CostItem() {}

  /**
   * Creates a cost item with allocation factor 1.0.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param costType the cost type
   * @param allocationKey the allocation key
   * @param name the item's name
   */
  public CostItem(
      long propertyId, int year, CostType costType, AllocationKey allocationKey, String name) {
    this.propertyId = propertyId;
    this.year = year;
    this.costType = Objects.requireNonNull(costType, "costType");
    this.allocationKey = Objects.requireNonNull(allocationKey, "allocationKey");
    this.name = Objects.requireNonNull(name, "name");
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public int getYear() {
    return year;
  }

  public CostType getCostType() {
    return costType;
  }

  public AllocationKey getAllocationKey() {
    return allocationKey;
  }

  public String getName() {
    return name;
  }

  public String getCostGroup() {
    return costGroup;
  }

  public void setCostGroup(String costGroup) {
    this.costGroup = costGroup;
  }

  public String getContractor() {
    return contractor;
  }

  public void setContractor(String contractor) {
    this.contractor = contractor;
  }

  public String getReference() {
    return reference;
  }

  public void setReference(String reference) {
    this.reference = reference;
  }

  public BigDecimal getAllocationFactor() {
    return allocationFactor;
  }

  /**
   * Sets the allocation factor (R-06).
   *
   * @param allocationFactor the factor, greater than 0
   * @throws IllegalArgumentException if the factor is null or not positive
   */
  public void setAllocationFactor(BigDecimal allocationFactor) {
    if (allocationFactor == null || allocationFactor.signum() <= 0) {
      throw new IllegalArgumentException("allocationFactor must be > 0: " + allocationFactor);
    }
    this.allocationFactor = allocationFactor;
  }

  public boolean isEnded() {
    return ended;
  }

  public void setEnded(boolean ended) {
    this.ended = ended;
  }

  /**
   * Changes cost type, allocation key and name. Property and year never change.
   *
   * @param costType the cost type
   * @param allocationKey the allocation key
   * @param name the item's name
   */
  public void reassign(CostType costType, AllocationKey allocationKey, String name) {
    this.costType = Objects.requireNonNull(costType, "costType");
    this.allocationKey = Objects.requireNonNull(allocationKey, "allocationKey");
    this.name = Objects.requireNonNull(name, "name");
  }

  /**
   * Returns a copy of this item for another settlement year, without invoices and not ended (F-31
   * "aus dem Vorjahr kopiert").
   *
   * @param targetYear the year of the copy
   * @return the new, unsaved item
   */
  public CostItem copyFor(int targetYear) {
    CostItem copy = new CostItem(propertyId, targetYear, costType, allocationKey, name);
    copy.costGroup = costGroup;
    copy.contractor = contractor;
    copy.reference = reference;
    copy.allocationFactor = allocationFactor;
    return copy;
  }
}
