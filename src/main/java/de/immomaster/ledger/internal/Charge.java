package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * Charge (Sollstellung, F-20): what a lease owes for one month and charge type. MONTHLY charges are
 * never changed after creation; changes are booked as CORRECTION charges (decision
 * 2026-11-30-ledger-retroactive-corrections). The lease is referenced by ID only.
 */
@Entity
@Table(name = "charge")
@Audited
public class Charge extends LedgerEntity {

  @Column(name = "lease_id", nullable = false)
  private Long leaseId;

  /** The month, stored as its first day. */
  @Column(name = "month", nullable = false)
  private LocalDate month;

  @Column(name = "due_date", nullable = false)
  private LocalDate dueDate;

  @Enumerated(EnumType.STRING)
  @Column(name = "charge_type", nullable = false, length = 30)
  private ChargeType chargeType;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ChargeOrigin origin;

  /** For origin SETTLEMENT: the settlement period (settlement's ID) and its release number. */
  @Column(name = "settlement_period_id")
  private Long settlementPeriodId;

  @Column(name = "release_number")
  private Integer releaseNumber;

  protected Charge() {}

  private Charge(
      long leaseId,
      YearMonth month,
      LocalDate dueDate,
      ChargeType chargeType,
      Money amount,
      ChargeOrigin origin) {
    this.leaseId = leaseId;
    this.month = Objects.requireNonNull(month, "month").atDay(1);
    this.dueDate = Objects.requireNonNull(dueDate, "dueDate");
    this.chargeType = Objects.requireNonNull(chargeType, "chargeType");
    this.amount = requireCents(Objects.requireNonNull(amount, "amount"));
    this.origin = Objects.requireNonNull(origin, "origin");
  }

  /**
   * Creates the monthly charge of a rent component (F-20, E-17).
   *
   * @param amount the amount for the month, prorated and rounded to cents; at least 0
   * @throws IllegalArgumentException if the amount is negative, not in cents or the type is not a
   *     rent component
   */
  static Charge monthly(
      long leaseId, YearMonth month, LocalDate dueDate, ChargeType chargeType, Money amount) {
    if (amount.isNegative()) {
      throw new IllegalArgumentException("monthly charge must not be negative: " + amount);
    }
    if (!chargeType.isRent()) {
      throw new IllegalArgumentException(chargeType + " is not a rent component");
    }
    return new Charge(leaseId, month, dueDate, chargeType, amount, ChargeOrigin.MONTHLY);
  }

  /**
   * Creates a correction of a month after a retroactive lease change (decision
   * 2026-11-30-ledger-retroactive-corrections): the difference between the new target and what is
   * already booked for the month and type. May be negative (BR-09).
   *
   * @param month the month it corrects
   * @param dueDate not before the booking date (decision 2026-12-01, rule 1)
   * @throws IllegalArgumentException if the amount is 0, not in cents or the type is not a rent
   *     component
   */
  static Charge correction(
      long leaseId, YearMonth month, LocalDate dueDate, ChargeType chargeType, Money amount) {
    if (amount.isZero()) {
      throw new IllegalArgumentException("a correction must not be 0");
    }
    if (!chargeType.isRent()) {
      throw new IllegalArgumentException(chargeType + " is not a rent component");
    }
    return new Charge(leaseId, month, dueDate, chargeType, amount, ChargeOrigin.CORRECTION);
  }

  /**
   * Creates a settlement booking line (F-25): the settlement balance ({@code SETTLEMENT_BALANCE},
   * positive = receivable, negative = credit note) or the closing of open prepayments of the period
   * (a prepayment type, negative; decision 2026-12-01 rule 5). Re-releases book the difference with
   * the new release number.
   *
   * @throws IllegalArgumentException if the amount is 0 or not in cents, or the release number is
   *     below 1
   */
  static Charge settlement(
      long leaseId,
      YearMonth month,
      LocalDate dueDate,
      ChargeType chargeType,
      Money amount,
      long settlementPeriodId,
      int releaseNumber) {
    if (amount.isZero()) {
      throw new IllegalArgumentException("a settlement line must not be 0");
    }
    if (releaseNumber < 1) {
      throw new IllegalArgumentException("releaseNumber must be >= 1");
    }
    Charge charge =
        new Charge(leaseId, month, dueDate, chargeType, amount, ChargeOrigin.SETTLEMENT);
    charge.settlementPeriodId = settlementPeriodId;
    charge.releaseNumber = releaseNumber;
    return charge;
  }

  public Long getSettlementPeriodId() {
    return settlementPeriodId;
  }

  public Integer getReleaseNumber() {
    return releaseNumber;
  }

  public long getLeaseId() {
    return leaseId;
  }

  public YearMonth getMonth() {
    return YearMonth.from(month);
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public ChargeType getChargeType() {
    return chargeType;
  }

  public Money getAmount() {
    return amount;
  }

  public ChargeOrigin getOrigin() {
    return origin;
  }
}
