package de.immomaster.lease.internal;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.hibernate.envers.Audited;

/**
 * Condition period (Konditionsperiode, F-11): rent components and household size valid from a day;
 * periods of one lease never overlap (BR-04, deferred DB constraint).
 */
@Entity
@Table(name = "condition_period")
@Audited
public class ConditionPeriod extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "lease_id", nullable = false, updatable = false)
  private Lease lease;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to")
  private LocalDate validTo;

  @Column(name = "household_size", nullable = false)
  private int householdSize;

  /** Reason of the change (UC-05: new lease, rent increase, prepayment adjustment, …), F-11. */
  @Column(name = "change_reason", nullable = false, length = 30)
  private String changeReason;

  @OneToMany(mappedBy = "conditionPeriod", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("componentType, id")
  private List<RentComponent> rentComponents = new ArrayList<>();

  protected ConditionPeriod() {}

  public ConditionPeriod(
      LocalDate validFrom, LocalDate validTo, int householdSize, String changeReason) {
    this.validFrom = validFrom;
    this.validTo = validTo;
    this.householdSize = householdSize;
    this.changeReason = changeReason;
  }

  void assignTo(Lease lease) {
    this.lease = lease;
  }

  /**
   * Ends this period on the given day (F-11: the previous period ends the day before the new one
   * starts).
   */
  public void endOn(LocalDate lastDay) {
    this.validTo = lastDay;
  }

  /**
   * Corrects the values of this period in place (a change on the day it starts, F-11). Call {@link
   * #clearRentComponents()} and flush first, then add the new components.
   */
  void correct(int householdSize, String changeReason) {
    this.householdSize = householdSize;
    this.changeReason = changeReason;
  }

  /** Removes all rent components; flush before adding new ones (the unique key is not deferred). */
  void clearRentComponents() {
    rentComponents.clear();
  }

  public RentComponent addRentComponent(RentComponent rentComponent) {
    LeaseUnit leaseUnit = rentComponent.getLeaseUnit();
    if (leaseUnit != null && leaseUnit.getLease() != lease) {
      throw new IllegalArgumentException("Lease unit belongs to another lease");
    }
    rentComponent.assignTo(this);
    rentComponents.add(rentComponent);
    return rentComponent;
  }

  public Lease getLease() {
    return lease;
  }

  public LocalDate getValidFrom() {
    return validFrom;
  }

  public LocalDate getValidTo() {
    return validTo;
  }

  public int getHouseholdSize() {
    return householdSize;
  }

  public String getChangeReason() {
    return changeReason;
  }

  public List<RentComponent> getRentComponents() {
    return Collections.unmodifiableList(rentComponents);
  }
}
