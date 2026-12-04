package de.immomaster.costs.internal;

import de.immomaster.costs.AllocationMethod;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.envers.Audited;

/**
 * Allocation key (Umlageschlüssel, R-03/R-05), seeded reference data. Code and method are fixed;
 * name and description appear in the settlement letter and can be maintained (E-19), so changes are
 * audited (F-81).
 */
@Entity
@Audited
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

  /**
   * Changes the texts shown in the settlement letter. Code and allocation method never change.
   *
   * @param name the new name
   * @param description the new description, may be null
   */
  public void updateTexts(String name, String description) {
    this.name = name;
    this.description = description;
  }
}
