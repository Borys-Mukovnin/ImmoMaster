package de.immomaster.costs.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.type.SqlTypes;

/**
 * Cost type (Kostenart, F-30): the § 2 BetrKV catalog no. 1–17 (seeded) plus custom types. Audited
 * (F-81) because the flags change how settlements are calculated.
 */
@Entity
@Audited
@Table(name = "cost_type")
public class CostType extends CostsEntity {

  /** Number in § 2 BetrKV; null for a custom cost type (needs the migration from #64). */
  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "betrkv_number")
  private Integer betrkvNumber;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false)
  private boolean allocatable = true;

  @Column(nullable = false)
  private boolean heating;

  protected CostType() {}

  /**
   * Creates a cost type.
   *
   * @param betrkvNumber number in § 2 BetrKV, or null for a custom type
   * @param name the name
   * @param allocatable whether costs of this type may be passed on to tenants
   * @param heating whether costs of this type are heating ancillary costs (F-34)
   */
  public CostType(Integer betrkvNumber, String name, boolean allocatable, boolean heating) {
    this.betrkvNumber = betrkvNumber;
    this.name = name;
    this.allocatable = allocatable;
    this.heating = heating;
  }

  public Integer getBetrkvNumber() {
    return betrkvNumber;
  }

  public String getName() {
    return name;
  }

  public boolean isAllocatable() {
    return allocatable;
  }

  public boolean isHeating() {
    return heating;
  }

  /**
   * Changes name and flags. The BetrKV number never changes.
   *
   * @param name the new name
   * @param allocatable whether costs of this type may be passed on to tenants
   * @param heating whether costs of this type are heating ancillary costs (F-34)
   */
  public void update(String name, boolean allocatable, boolean heating) {
    this.name = name;
    this.allocatable = allocatable;
    this.heating = heating;
  }

  /**
   * Returns whether this is one of the seeded § 2 BetrKV types (no. 1–17).
   *
   * @return true for BetrKV types, false for custom types
   */
  public boolean isBetrkv() {
    return betrkvNumber != null;
  }
}
