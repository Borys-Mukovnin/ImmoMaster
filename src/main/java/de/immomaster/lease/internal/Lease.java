package de.immomaster.lease.internal;

import de.immomaster.lease.LeaseType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.hibernate.envers.Audited;

/**
 * Lease (Mietvertrag, F-10), aggregate root of the lease module (spec 2.3.4). Parties, lease units,
 * condition periods (with their rent components) and deposits (with their payments) are composed
 * parts: they are saved, versioned and deleted only through the lease. The status (2.3.3) is
 * derived, only the draft flag is stored.
 */
@Entity
@Table(name = "lease")
@Audited
public class Lease extends LeaseEntity {

  @Column(name = "lease_number", nullable = false, unique = true, length = 30)
  private String leaseNumber;

  @Enumerated(EnumType.STRING)
  @Column(name = "lease_type", nullable = false, length = 20)
  private LeaseType leaseType;

  @Column(name = "start_date", nullable = false)
  private LocalDate startDate;

  /** Null for an open-ended lease. */
  @Column(name = "end_date")
  private LocalDate endDate;

  @Column(name = "notice_period_months", nullable = false)
  private int noticePeriodMonths;

  @Column(name = "termination_received_on")
  private LocalDate terminationReceivedOn;

  /** {@code TENANT} or {@code LANDLORD}; typed with the termination (F-13). */
  @Column(name = "terminated_by", length = 20)
  private String terminatedBy;

  @Column(nullable = false)
  private boolean draft;

  @Column(name = "anonymized_on")
  private LocalDate anonymizedOn;

  @OneToMany(mappedBy = "lease", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("validFrom, id")
  private List<LeaseParty> parties = new ArrayList<>();

  @OneToMany(mappedBy = "lease", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("validFrom, id")
  private List<LeaseUnit> leaseUnits = new ArrayList<>();

  @OneToMany(mappedBy = "lease", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("validFrom, id")
  private List<ConditionPeriod> conditionPeriods = new ArrayList<>();

  @OneToMany(mappedBy = "lease", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("id")
  private List<Deposit> deposits = new ArrayList<>();

  protected Lease() {}

  public Lease(
      String leaseNumber,
      LeaseType leaseType,
      LocalDate startDate,
      LocalDate endDate,
      int noticePeriodMonths) {
    this.leaseNumber = leaseNumber;
    this.leaseType = leaseType;
    this.startDate = startDate;
    this.endDate = endDate;
    this.noticePeriodMonths = noticePeriodMonths;
    this.draft = true;
  }

  public LeaseParty addParty(LeaseParty party) {
    party.assignTo(this);
    parties.add(party);
    return party;
  }

  public LeaseUnit addLeaseUnit(LeaseUnit leaseUnit) {
    leaseUnit.assignTo(this);
    leaseUnits.add(leaseUnit);
    return leaseUnit;
  }

  public ConditionPeriod addConditionPeriod(ConditionPeriod conditionPeriod) {
    conditionPeriod.assignTo(this);
    conditionPeriods.add(conditionPeriod);
    return conditionPeriod;
  }

  public Deposit addDeposit(Deposit deposit) {
    deposit.assignTo(this);
    deposits.add(deposit);
    return deposit;
  }

  public String getLeaseNumber() {
    return leaseNumber;
  }

  public LeaseType getLeaseType() {
    return leaseType;
  }

  public LocalDate getStartDate() {
    return startDate;
  }

  public LocalDate getEndDate() {
    return endDate;
  }

  public int getNoticePeriodMonths() {
    return noticePeriodMonths;
  }

  public LocalDate getTerminationReceivedOn() {
    return terminationReceivedOn;
  }

  public String getTerminatedBy() {
    return terminatedBy;
  }

  public boolean isDraft() {
    return draft;
  }

  public void setDraft(boolean draft) {
    this.draft = draft;
  }

  public LocalDate getAnonymizedOn() {
    return anonymizedOn;
  }

  public List<LeaseParty> getParties() {
    return Collections.unmodifiableList(parties);
  }

  public List<LeaseUnit> getLeaseUnits() {
    return Collections.unmodifiableList(leaseUnits);
  }

  public List<ConditionPeriod> getConditionPeriods() {
    return Collections.unmodifiableList(conditionPeriods);
  }

  public List<Deposit> getDeposits() {
    return Collections.unmodifiableList(deposits);
  }
}
