package de.immomaster.costs.internal;

import de.immomaster.costs.AllocationMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

/** Allocation key (Umlageschlüssel, R-03/R-05), seeded reference data. Not audited. */
@Entity
@Table(name = "allocation_key")
public class AllocationKey extends CostsEntity {

  @Column(nullable = false, length = 10)
  private String code;

  @Column(nullable = false, length = 200)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(name = "allocation_method", nullable = false, length = 10)
  private AllocationMethod allocationMethod;

  @Column(length = 1000)
  private String description;

  protected AllocationKey() {}

  public String getCode() {
    return code;
  }

  public String getName() {
    return name;
  }

  public AllocationMethod getAllocationMethod() {
    return allocationMethod;
  }

  public String getDescription() {
    return description;
  }
}
