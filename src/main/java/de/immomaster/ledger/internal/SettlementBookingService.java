package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.ledger.SettlementBooking;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The ledger side of the settlement (F-25, F-43, R-10, E-02), as fixed in decision
 * 2026-12-01-ledger-negative-charges-and-reference-date (rules 3, 5, 6):
 *
 * <ul>
 *   <li>VZ_SOLL and VZ_IST per month and prepayment type, at least 0 and VZ_IST ≤ VZ_SOLL, never
 *       counting the period's own settlement bookings (so a re-release sees the same values).
 *   <li>The settlement balance is booked per release: the difference to what earlier releases of
 *       the period booked. The open prepayments of the period are closed with negative lines.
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
  private final AllocationService allocation;
  private final LeaseLock lock;
  private final ApplicationEventPublisher events;

  SettlementBookingService(
      ChargeRepository charges,
      PaymentRepository payments,
      AllocationService allocation,
      LeaseLock lock,
      ApplicationEventPublisher events) {
    this.charges = charges;
    this.payments = payments;
    this.allocation = allocation;
    this.lock = lock;
    this.events = events;
  }

  /** See {@link de.immomaster.ledger.LedgerService#prepaymentsFor}. */
  List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period) {
    List<YearMonth> months = months(period);
    List<Charge> all = charges.findByLease(leaseId);
    Set<Long> ownPeriods = settlementPeriodsClosing(all, months);
    List<Charge> considered = all.stream().filter(c -> !isOwnBooking(c, ownPeriods)).toList();
    Result result = allocate(leaseId, considered);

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
    long leaseId = booking.leaseId();
    lock.lock(leaseId);
    List<Charge> all = charges.findByLease(leaseId);
    List<Charge> own =
        all.stream()
            .filter(c -> c.getOrigin() == ChargeOrigin.SETTLEMENT)
            .filter(c -> Objects.equals(c.getSettlementPeriodId(), booking.settlementPeriodId()))
            .toList();
    Money bookedBalance =
        Money.sum(
            own.stream()
                .filter(c -> c.getChargeType() == ChargeType.SETTLEMENT_BALANCE)
                .map(Charge::getAmount)
                .toList());
    Integer latest = own.stream().map(Charge::getReleaseNumber).max(Integer::compare).orElse(null);
    if (latest != null) {
      if (booking.releaseNumber() < latest) {
        throw new IllegalStateException(
            "Release "
                + latest
                + " of settlement period "
                + booking.settlementPeriodId()
                + " is already booked for lease "
                + leaseId
                + "; "
                + booking.releaseNumber()
                + " is older");
      }
      if (booking.releaseNumber() == latest) {
        if (bookedBalance.equals(booking.chargeAmount())) {
          return; // the same release again: nothing to do
        }
        throw new IllegalStateException(
            "Release "
                + latest
                + " of settlement period "
                + booking.settlementPeriodId()
                + " was booked for lease "
                + leaseId
                + " with another balance");
      }
    }

    Set<YearMonth> changed = new HashSet<>();
    Money balanceDifference = booking.chargeAmount().minus(bookedBalance);
    if (!balanceDifference.isZero()) {
      YearMonth month = YearMonth.from(booking.dueDate());
      charges.save(
          Charge.settlement(
              leaseId,
              month,
              booking.dueDate(),
              ChargeType.SETTLEMENT_BALANCE,
              balanceDifference,
              booking.settlementPeriodId(),
              booking.releaseNumber()));
      changed.add(month);
    }

    // Rule 5: close the open prepayments of the period; computed without the period's own lines.
    List<YearMonth> months = months(booking.period());
    List<Charge> others = all.stream().filter(c -> !own.contains(c)).toList();
    Result result = allocate(leaseId, others);
    for (YearMonth month : months) {
      for (ChargeType type : PREPAYMENT_TYPES) {
        Money open = Money.ZERO;
        for (Charge c : others) {
          if (c.getChargeType() == type && c.getMonth().equals(month)) {
            open = open.plus(result.open().getOrDefault(c.getId(), Money.ZERO));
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
                  leaseId,
                  month,
                  booking.dueDate(),
                  type,
                  difference,
                  booking.settlementPeriodId(),
                  booking.releaseNumber()));
          changed.add(month);
        }
      }
    }
    charges.flush();
    allocation.reallocate(leaseId, true);
    changed.forEach(month -> events.publishEvent(new LedgerChangedEvent(leaseId, month)));
  }

  private Result allocate(long leaseId, List<Charge> considered) {
    return Allocator.allocate(
        AllocationService.rows(considered),
        AllocationService.paymentRows(payments.findByLease(leaseId)),
        allocation.order());
  }

  /** Settlement periods that closed prepayments in these months: the period's own bookings. */
  private static Set<Long> settlementPeriodsClosing(List<Charge> all, List<YearMonth> months) {
    Set<Long> periods = new HashSet<>();
    for (Charge c : all) {
      if (c.getOrigin() == ChargeOrigin.SETTLEMENT
          && c.getChargeType().isPrepayment()
          && months.contains(c.getMonth())) {
        periods.add(c.getSettlementPeriodId());
      }
    }
    return periods;
  }

  private static boolean isOwnBooking(Charge c, Set<Long> ownPeriods) {
    return c.getOrigin() == ChargeOrigin.SETTLEMENT
        && ownPeriods.contains(c.getSettlementPeriodId());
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
