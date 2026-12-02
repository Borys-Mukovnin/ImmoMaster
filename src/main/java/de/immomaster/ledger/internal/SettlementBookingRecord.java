package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * One booked release of a settlement for a lease (F-25, F-46; decision 2026-12-01 rule 6). It is
 * the idempotency key and keeps the period's dates, also when the release booked no difference.
 */
@Entity
@Table(name = "settlement_booking")
@Audited
public class SettlementBookingRecord extends LedgerEntity {

  @Column(name = "lease_id", nullable = false)
  private Long leaseId;

  @Column(name = "settlement_period_id", nullable = false)
  private Long settlementPeriodId;

  @Column(name = "release_number", nullable = false)
  private Integer releaseNumber;

  @Column(name = "period_start", nullable = false)
  private LocalDate periodStart;

  @Column(name = "period_end", nullable = false)
  private LocalDate periodEnd;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money balance;

  @Column(nullable = false)
  private boolean reversed;

  /**
   * The day this release was booked; the first release's day fixes the period's values (rule 3).
   */
  @Column(name = "booked_on", nullable = false)
  private LocalDate bookedOn;

  protected SettlementBookingRecord() {}

  SettlementBookingRecord(
      long leaseId,
      long settlementPeriodId,
      int releaseNumber,
      DateRange period,
      Money balance,
      boolean reversed,
      LocalDate bookedOn) {
    this.leaseId = leaseId;
    this.settlementPeriodId = settlementPeriodId;
    this.releaseNumber = releaseNumber;
    this.periodStart = Objects.requireNonNull(period, "period").start();
    this.periodEnd = Objects.requireNonNull(period.end(), "period end");
    this.balance = requireCents(Objects.requireNonNull(balance, "balance"));
    this.reversed = reversed;
    this.bookedOn = Objects.requireNonNull(bookedOn, "bookedOn");
  }

  public long getSettlementPeriodId() {
    return settlementPeriodId;
  }

  public int getReleaseNumber() {
    return releaseNumber;
  }

  public DateRange getPeriod() {
    return DateRange.of(periodStart, periodEnd);
  }

  /** R-11 sign: > 0 credit for the tenant, < 0 amount due. */
  public Money getBalance() {
    return balance;
  }

  public boolean isReversed() {
    return reversed;
  }

  public LocalDate getBookedOn() {
    return bookedOn;
  }
}
