package de.immomaster.lease.internal;

import de.immomaster.lease.LeaseStatus;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.TerminatingParty;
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
 *
 * <p><b>Locking rule (F-85):</b> the version of the lease is the lock of the whole aggregate. A
 * change to an existing part (e.g. ending a condition period) does not raise it by itself, so every
 * service that changes a lease loads it, compares the version the form carries (a stale one is
 * rejected) and then raises it at once with {@code em.lock(lease,
 * LockModeType.PESSIMISTIC_FORCE_INCREMENT)}. After the flush, {@link #getVersion()} is then the
 * committed version, which the service returns for the form's next save (see {@code
 * LeaseWriteServiceImpl}).
 *
 * <p>The collections are bags: fetch at most one of them per query (fetch join or entity graph).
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

  @Column(length = 1000)
  private String remark;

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

  void removeParty(LeaseParty party) {
    parties.remove(party);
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

  public String getRemark() {
    return remark;
  }

  /** Sets the remark of a draft; {@code null} for none. */
  void changeRemark(String remark) {
    requireDraft();
    this.remark = remark;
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

  /**
   * Records the termination (F-13) and moves the end of the lease to {@code endDate}. Lease units,
   * parties and condition periods that ran to the former end (or open-ended, or beyond the new end)
   * end with the lease, so occupancy and charges stop there (F-16: the occupancy counts the stored
   * validity). Parts that ended earlier keep their end. Check before that no part starts after
   * {@code endDate}.
   */
  void terminate(LocalDate receivedOn, TerminatingParty terminatedBy, LocalDate endDate) {
    LocalDate formerEnd = this.endDate;
    leaseUnits.forEach(u -> u.endOn(followEnd(u.getValidTo(), formerEnd, endDate)));
    parties.forEach(p -> p.endOn(followEnd(p.getValidTo(), formerEnd, endDate)));
    conditionPeriods.forEach(cp -> cp.endOn(followEnd(cp.getValidTo(), formerEnd, endDate)));
    this.terminationReceivedOn = receivedOn;
    this.terminatedBy = terminatedBy.name();
    this.endDate = endDate;
  }

  /**
   * The end of a part (lease unit, party, condition period) after the lease end moved from {@code
   * formerEnd} to {@code newEnd}: a part that ran to the former end, was open-ended or ran beyond
   * the new end follows the lease; one that ended earlier keeps its end.
   */
  static LocalDate followEnd(LocalDate partEnd, LocalDate formerEnd, LocalDate newEnd) {
    if (partEnd == null || partEnd.equals(formerEnd) || partEnd.isAfter(newEnd)) {
      return newEnd;
    }
    return partEnd;
  }

  /** Who terminated; {@code null} if the lease was not terminated. */
  public TerminatingParty getTerminatingParty() {
    return terminatedBy == null ? null : TerminatingParty.valueOf(terminatedBy);
  }

  /** The status at the reference date, derived from the data (spec 2.3.3). */
  public LeaseStatus statusOn(LocalDate referenceDate) {
    if (anonymizedOn != null) {
      return LeaseStatus.ANONYMIZED;
    }
    if (draft) {
      return LeaseStatus.DRAFT;
    }
    if (referenceDate.isBefore(startDate)) {
      return LeaseStatus.FUTURE;
    }
    if (endDate != null && endDate.isBefore(referenceDate)) {
      return LeaseStatus.ENDED;
    }
    if (terminationReceivedOn != null && !terminationReceivedOn.isAfter(referenceDate)) {
      return LeaseStatus.TERMINATED;
    }
    return LeaseStatus.ACTIVE;
  }

  /**
   * Replaces the head data of a draft (F-10, „Entwurf speichern“). An active lease changes only
   * through condition periods, termination etc. (F-11 to F-13).
   *
   * @throws IllegalStateException if the lease is no longer a draft
   */
  void replaceDraftHead(
      LeaseType leaseType, LocalDate startDate, LocalDate endDate, int noticePeriodMonths) {
    requireDraft();
    this.leaseType = leaseType;
    this.startDate = startDate;
    this.endDate = endDate;
    this.noticePeriodMonths = noticePeriodMonths;
  }

  /**
   * Removes the condition periods (with their rent components) of a draft, so they can be entered
   * anew. Flush before {@link #clearDraftUnitsAndParties()}: the components reference the units.
   *
   * @throws IllegalStateException if the lease is no longer a draft
   */
  void clearDraftConditionPeriods() {
    requireDraft();
    conditionPeriods.clear();
  }

  /**
   * Removes the lease units and parties of a draft, so they can be entered anew.
   *
   * @throws IllegalStateException if the lease is no longer a draft
   */
  void clearDraftUnitsAndParties() {
    requireDraft();
    leaseUnits.clear();
    parties.clear();
  }

  private void requireDraft() {
    if (!draft) {
      throw new IllegalStateException("Only a draft can be replaced");
    }
  }

  /** Completes the draft (F-10): the lease is then fully recorded and no longer a draft. */
  public void finishDraft() {
    this.draft = false;
  }

  /**
   * Removes the personal free text held by the lease (remark, offset notes) and marks it anonymized
   * (F-82, E-11). Amounts, periods, units and party links stay; the persons themselves are
   * anonymized in masterdata.
   *
   * @param anonymizedOn the day of the deletion run
   */
  void anonymize(LocalDate anonymizedOn) {
    deposits.forEach(Deposit::clearOffsetNote);
    this.remark = null;
    this.anonymizedOn = anonymizedOn;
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
