package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * Individual settlement (Einzelabrechnung) of one party (lease) in a period. The values are frozen
 * at release (enforced by the settlement services). The lease is referenced by ID only.
 */
@Entity
@Table(name = "party_settlement")
@Audited
public class PartySettlement extends SettlementEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "settlement_period_id", nullable = false)
  private SettlementPeriod settlementPeriod;

  @Column(name = "lease_id", nullable = false)
  private Long leaseId;

  @Column(name = "usage_from", nullable = false)
  private LocalDate usageFrom;

  @Column(name = "usage_to", nullable = false)
  private LocalDate usageTo;

  @Column(name = "usage_days", nullable = false)
  private int usageDays;

  @Column(name = "cost_share", nullable = false, precision = 14, scale = 2)
  private Money costShare;

  @Column(name = "prepayment_paid", nullable = false, precision = 14, scale = 2)
  private Money prepaymentPaid;

  @Column(name = "prepayment_due", nullable = false, precision = 14, scale = 2)
  private Money prepaymentDue;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money balance;

  @Column(name = "pdf_path", length = 500)
  private String pdfPath;

  @Column(name = "letter_version")
  private Integer letterVersion;

  protected PartySettlement() {}

  /**
   * Creates the settlement of a party. All amounts are rounded to cents by the engine (R-12).
   *
   * @param settlementPeriod the period
   * @param leaseId the lease (party)
   * @param usagePeriod the party's usage period within the settlement period, a closed range
   * @param usageDays the party's usage days (each day counted once), at least 1
   * @param costShare the cost share (Kostenanteil)
   * @param prepaymentPaid prepayments paid and credited (VZ_IST, E-02)
   * @param prepaymentDue prepayments due (VZ_SOLL, informative)
   * @param balance VZ_IST − cost share; positive = credit, negative = amount due (R-11)
   * @throws IllegalArgumentException if usage data are inconsistent, an amount is not in whole
   *     cents, or the balance does not equal VZ_IST − cost share
   * @throws IllegalStateException if the period is released or closed: its results are frozen
   *     (F-46)
   */
  public PartySettlement(
      SettlementPeriod settlementPeriod,
      long leaseId,
      DateRange usagePeriod,
      int usageDays,
      Money costShare,
      Money prepaymentPaid,
      Money prepaymentDue,
      Money balance) {
    this.settlementPeriod = Objects.requireNonNull(settlementPeriod, "settlementPeriod");
    if (settlementPeriod.getStatus().isLocked()) {
      throw new IllegalStateException("the results of a released period are frozen (F-46)");
    }
    this.leaseId = leaseId;
    Objects.requireNonNull(usagePeriod, "usagePeriod");
    if (usagePeriod.isOpen()) {
      throw new IllegalArgumentException("usage period needs an end date");
    }
    DateRange period = settlementPeriod.getPeriod();
    if (!period.contains(usagePeriod.start()) || !period.contains(usagePeriod.end())) {
      throw new IllegalArgumentException("usage period must lie within the settlement period");
    }
    if (usageDays < 1 || usageDays > usagePeriod.days()) {
      throw new IllegalArgumentException(
          "usage days must be between 1 and the days of the usage period: " + usageDays);
    }
    this.usageFrom = usagePeriod.start();
    this.usageTo = usagePeriod.end();
    this.usageDays = usageDays;
    this.costShare = requireCents(costShare, "costShare");
    this.prepaymentPaid = requireCents(prepaymentPaid, "prepaymentPaid");
    this.prepaymentDue = requireCents(prepaymentDue, "prepaymentDue");
    this.balance = requireCents(balance, "balance");
    if (!balance.equals(prepaymentPaid.minus(costShare))) {
      throw new IllegalArgumentException("balance must equal prepaymentPaid − costShare (R-11)");
    }
  }

  public SettlementPeriod getSettlementPeriod() {
    return settlementPeriod;
  }

  public Long getLeaseId() {
    return leaseId;
  }

  /**
   * Returns the usage period of the party.
   *
   * @return a closed range
   */
  public DateRange getUsagePeriod() {
    return DateRange.of(usageFrom, usageTo);
  }

  public int getUsageDays() {
    return usageDays;
  }

  public Money getCostShare() {
    return costShare;
  }

  public Money getPrepaymentPaid() {
    return prepaymentPaid;
  }

  public Money getPrepaymentDue() {
    return prepaymentDue;
  }

  public Money getBalance() {
    return balance;
  }

  public String getPdfPath() {
    return pdfPath;
  }

  /**
   * Returns the version of the last letter (= release number it was generated for, F-46).
   *
   * @return the version, or null if no letter exists yet
   */
  public Integer getLetterVersion() {
    return letterVersion;
  }

  /**
   * Records a generated letter.
   *
   * @param pdfPath where the PDF is stored
   * @param letterVersion the release number the letter belongs to; must be the period's current
   *     release number (F-46: the letters of a release carry its number)
   * @throws IllegalStateException if the period is not released or closed
   * @throws IllegalArgumentException if the version differs from the period's release number
   */
  public void recordLetter(String pdfPath, int letterVersion) {
    if (!settlementPeriod.getStatus().isLocked()) {
      throw new IllegalStateException("letters exist only for released periods");
    }
    if (letterVersion != settlementPeriod.getReleaseNumber()) {
      throw new IllegalArgumentException(
          "letter version "
              + letterVersion
              + " must equal the release number "
              + settlementPeriod.getReleaseNumber());
    }
    this.pdfPath = Objects.requireNonNull(pdfPath, "pdfPath");
    this.letterVersion = letterVersion;
  }
}
