package de.immomaster.lease.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.RentComponentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.envers.Audited;

/**
 * Rent component (Mietbestandteil, F-11): monthly amount of one type within a condition period,
 * optionally tied to a lease unit (e.g. additional rent for a garage).
 */
@Entity
@Table(name = "rent_component")
@Audited
public class RentComponent extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "condition_period_id", nullable = false, updatable = false)
  private ConditionPeriod conditionPeriod;

  /** Same aggregate, so a JPA reference is allowed; null if not tied to a lease unit. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "lease_unit_id")
  private LeaseUnit leaseUnit;

  @Enumerated(EnumType.STRING)
  @Column(name = "component_type", nullable = false, length = 30)
  private RentComponentType componentType;

  @Column(name = "monthly_amount", nullable = false, precision = 14, scale = 2)
  private Money monthlyAmount;

  protected RentComponent() {}

  public RentComponent(RentComponentType componentType, Money monthlyAmount, LeaseUnit leaseUnit) {
    this.componentType = componentType;
    this.monthlyAmount = requireCents(monthlyAmount);
    this.leaseUnit = leaseUnit;
  }

  void assignTo(ConditionPeriod conditionPeriod) {
    this.conditionPeriod = conditionPeriod;
  }

  public ConditionPeriod getConditionPeriod() {
    return conditionPeriod;
  }

  public LeaseUnit getLeaseUnit() {
    return leaseUnit;
  }

  public RentComponentType getComponentType() {
    return componentType;
  }

  public Money getMonthlyAmount() {
    return monthlyAmount;
  }
}
