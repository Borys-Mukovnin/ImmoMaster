package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.ledger.SettlementBooking;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The ledger side of the settlement (F-25, F-43, R-10, E-02), as fixed in decision
 * 2026-12-01-ledger-negative-charges-and-reference-date (rules 3, 5, 6):
 *
 * <ul>
 *   <li>VZ_SOLL and VZ_IST per month and prepayment type, at least 0 and VZ_IST ≤ VZ_SOLL, never
 *       counting the bookings of the settlement periods that cover these months, and computed as at
 *       the period's first release (so a re-release sees the same values).
 *   <li>Every release is recorded ({@link SettlementBookingRecord}); the balance is booked as the
 *       difference to earlier releases, in the month of the first balance line, and the open
 *       prepayments of the period are closed. A reversal (lease no longer part of the period) takes
 *       back both.
 * </ul>
 */
@Service
@Transactional(readOnly = true)
class SettlementBookingService {

  private static final List<ChargeType> PREPAYMENT_TYPES =
      List.of(
          ChargeType.PREPAYMENT_OPERATING,
          ChargeType.PREPAYMENT_HEATING,
          ChargeType.PREPAYMENT_UTILITIES);

  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final SettlementBookingRecordRepository records;
  private final AllocationService allocation;
  private final LeaseLock lock;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  SettlementBookingService(
      ChargeRepository charges,
      PaymentRepository payments,
      SettlementBookingRecordRepository records,
      AllocationService allocation,
      LeaseLock lock,
      ApplicationEventPublisher events,
      ObjectProvider<Clock> clock) {
    this.charges = charges;
    this.payments = payments;
    this.records = records;
    this.allocation = allocation;
    this.lock = lock;
    this.events = events;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  /** See {@link de.immomaster.ledger.LedgerService#prepaymentsFor}. */
  List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period) {
    List<YearMonth> months = months(period);
    Set<Long> ownPeriods = new HashSet<>();
    LocalDate asOf = LocalDate.now(clock);
    for (SettlementBookingRecord record : records.findByLease(leaseId)) {
      if (record.getPeriod().overlaps(period)) {
        ownPeriods.add(record.getSettlementPeriodId());
        if (record.getBookedOn().isBefore(asOf)) {
          asOf = record.getBookedOn(); // the first release of the period (rule 3)
        }
      }
    }
    List<Charge> considered =
        dueBy(
            charges.findByLease(leaseId).stream()
                .filter(c ->
                    !(c.getOrigin() == ChargeOrigin.SETTLEMENT
                        && ownPeriods.contains(c.getSettlementPeriodId())))
                .toList(),
            asOf);
    Result result = allocate(leaseId, considered, asOf);

    List<PrepaymentSummary> summaries = new ArrayList<>();
    for (ChargeType type : PREPAYMENT_TYPES) {
      Money due = Money.ZERO;
      Money paid = Money.ZERO;
      for (YearMonth month : months) {
        Money monthDue = Money.ZERO;
        Money monthPaid = Money.ZERO;
        for (Charge c : considered) {
          if (c.getChargeType() == type && c.getMonth().equals(month)) {
            Money net = result.net().getOrDefault(c.getId(), Money.ZERO);
            monthDue = monthDue.plus(net);
            monthPaid =
                monthPaid.plus(net.minus(result.open().getOrDefault(c.getId(), Money.ZERO)));
          }
        }
        due = due.plus(monthDue);
        paid = paid.plus(monthPaid.isGreaterThan(monthDue) ? monthDue : monthPaid);
      }
      summaries.add(new PrepaymentSummary(type, due, paid));
    }
    return summaries;
  }

  /** See {@link de.immomaster.ledger.LedgerService#bookSettlementResult}. */
  @Transactional
  void book(SettlementBooking booking) {
    apply(
        booking.leaseId(),
        booking.settlementPeriodId(),
        booking.releaseNumber(),
        booking.period(),
        booking.balance(),
        booking.dueDate(),
        false);
  }

  /** See {@link de.immomaster.ledger.LedgerService#reverseSettlementResult}. */
  @Transactional
  void reverse(long leaseId, long settlementPeriodId, int releaseNumber) {
    SettlementBookingRecord latest =
        records
            .findFirstByLeaseIdAndSettlementPeriodIdOrderByReleaseNumberDesc(
                leaseId, settlementPeriodId)
            .orElse(null);
    if (latest == null) {
      return; // never booked: nothing to reverse
    }
    apply(
        leaseId,
        settlementPeriodId,
        releaseNumber,
        latest.getPeriod(),
        Money.ZERO,
        LocalDate.now(clock),
        true);
  }

  private void apply(
      long leaseId,
      long periodId,
      int releaseNumber,
      DateRange period,
      Money balance,
      LocalDate dueDate,
      boolean reversal) {
    lock.lock(leaseId);
    Optional<SettlementBookingRecord> latest =
        records.findFirstByLeaseIdAndSettlementPeriodIdOrderByReleaseNumberDesc(leaseId, periodId);
    if (latest.isPresent()) {
      SettlementBookingRecord last = latest.get();
      if (releaseNumber < last.getReleaseNumber()) {
        throw new IllegalStateException(
            "Release "
                + last.getReleaseNumber()
                + " of settlement period "
                + periodId
                + " is already booked for lease "
                + leaseId
                + "; "
                + releaseNumber
                + " is older");
      }
      if (releaseNumber == last.getReleaseNumber()) {
        if (last.isReversed() == reversal
            && last.getBalance().equals(balance)
            && last.getPeriod().equals(period)) {
          return; // the same release again: nothing to do
        }
        throw new IllegalStateException(
            "Release "
                + releaseNumber
                + " of settlement period "
                + periodId
                + " was booked for lease "
                + leaseId
                + " with another result");
      }
    }
    LocalDate today = LocalDate.now(clock);
    // Rule 3: every release sees the account as at the period's first release, so payments that
    // arrive later never count for the period (rule 5), also on a re-release.
    LocalDate asOf =
        records
            .findFirstByLeaseIdAndSettlementPeriodIdOrderByReleaseNumberAsc(leaseId, periodId)
            .map(SettlementBookingRecord::getBookedOn)
            .orElse(today);
    records.save(
        new SettlementBookingRecord(
            leaseId, periodId, releaseNumber, period, balance, reversal, today));

    List<Charge> all = charges.findByLease(leaseId);
    List<Charge> own =
        all.stream()
            .filter(c -> c.getOrigin() == ChargeOrigin.SETTLEMENT)
            .filter(c -> Objects.equals(c.getSettlementPeriodId(), periodId))
            .toList();
    Set<YearMonth> changed = new HashSet<>();

    // Rule 6: the balance as the difference to what earlier releases booked.
    List<Charge> bookedBalanceLines =
        own.stream().filter(c -> c.getChargeType() == ChargeType.SETTLEMENT_BALANCE).toList();
    Money bookedBalance = Money.sum(bookedBalanceLines.stream().map(Charge::getAmount).toList());
    Money balanceDifference = balance.negate().minus(bookedBalance);
    if (!balanceDifference.isZero()) {
      // Rule 1: a difference goes into the month of the period's first balance line, so it nets
      // against it (rule 2) instead of becoming a credit for other open items.
      YearMonth month =
          bookedBalanceLines.stream()
              .map(Charge::getMonth)
              .min(YearMonth::compareTo)
              .orElse(YearMonth.from(dueDate));
      charges.save(
          Charge.settlement(
              leaseId,
              month,
              dueDate,
              ChargeType.SETTLEMENT_BALANCE,
              balanceDifference,
              periodId,
              releaseNumber));
      changed.add(month);
    }

    // Rule 5: close the open prepayments of the period (computed without the period's own lines);
    // a reversal takes the closing back.
    List<Charge> others = dueBy(all.stream().filter(c -> !own.contains(c)).toList(), asOf);
    Result result = allocate(leaseId, others, asOf);
    for (YearMonth month : months(period)) {
      for (ChargeType type : PREPAYMENT_TYPES) {
        Money open = Money.ZERO;
        if (!reversal) {
          for (Charge c : others) {
            if (c.getChargeType() == type && c.getMonth().equals(month)) {
              open = open.plus(result.open().getOrDefault(c.getId(), Money.ZERO));
            }
          }
        }
        Money bookedClosing =
            Money.sum(
                own.stream()
                    .filter(c -> c.getChargeType() == type && c.getMonth().equals(month))
                    .map(Charge::getAmount)
                    .toList());
        Money difference = open.negate().minus(bookedClosing);
        if (!difference.isZero()) {
          charges.save(
              Charge.settlement(
                  leaseId, month, dueDate, type, difference, periodId, releaseNumber));
          changed.add(month);
        }
      }
    }
    charges.flush();
    allocation.reallocate(leaseId, true);
    changed.forEach(month -> events.publishEvent(new LedgerChangedEvent(leaseId, month)));
  }

  /** The allocation as at a date (rule 4): only payments dated on or before it count. */
  private Result allocate(long leaseId, List<Charge> considered, LocalDate asOf) {
    return Allocator.allocate(
        AllocationService.rows(considered),
        AllocationService.paymentRows(
            payments.findByLease(leaseId).stream()
                .filter(p -> !p.getPaymentDate().isAfter(asOf))
                .toList()),
        allocation.order());
  }

  /** Charges due on or before the date (rule 4). */
  private static List<Charge> dueBy(List<Charge> charges, LocalDate asOf) {
    return charges.stream().filter(c -> !c.getDueDate().isAfter(asOf)).toList();
  }

  /** The months that overlap the (closed) period, e.g. August for 15.08.–31.12. */
  private static List<YearMonth> months(DateRange period) {
    Objects.requireNonNull(period, "period");
    if (period.isOpen()) {
      throw new IllegalArgumentException("the period must have an end date");
    }
    List<YearMonth> months = new ArrayList<>();
    for (YearMonth m = YearMonth.from(period.start());
        !m.isAfter(YearMonth.from(period.end()));
        m = m.plusMonths(1)) {
      months.add(m);
    }
    return months;
  }
}
