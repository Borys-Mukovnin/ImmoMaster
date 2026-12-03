package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates the monthly charges of leases (F-20, UC-16) from the lease module's public API. It is
 * idempotent: a month that already has MONTHLY charges for a lease is skipped, so the scheduler,
 * the lease listener and repeated runs only fill in what is missing (catch-up from the lease
 * start). Changes to months that already have charges are corrections (#12), not handled here.
 *
 * <p>Months before {@code immomaster.ledger.charges-from} get no charges: they were settled in the
 * old Excel solution (decision 2026-12-03-ledger-charges-from-cut-over).
 */
@Service
class MonthlyChargeService {

  private static final Logger log = LoggerFactory.getLogger(MonthlyChargeService.class);
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  /** Earlier than any lease; "all leases up to now" for the catch-up. */
  private static final LocalDate BEGINNING = LocalDate.of(1900, 1, 1);

  private final LeaseService leases;
  private final ChargeRepository charges;
  private final ApplicationEventPublisher events;
  private final LeaseLock lock;
  private final AllocationService allocation;
  private final YearMonth chargesFrom;
  private final Clock clock;

  MonthlyChargeService(
      LeaseService leases,
      ChargeRepository charges,
      ApplicationEventPublisher events,
      LeaseLock lock,
      AllocationService allocation,
      @Value("${immomaster.ledger.charges-from}") YearMonth chargesFrom,
      ObjectProvider<Clock> clock) {
    this.leases = leases;
    this.charges = charges;
    this.events = events;
    this.lock = lock;
    this.allocation = allocation;
    this.chargesFrom = chargesFrom;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  /** The current month in Berlin; charges are generated up to and including it. */
  YearMonth currentMonth() {
    return YearMonth.now(clock);
  }

  /**
   * Creates the missing monthly charges of one lease from its start, but not before the cut-over
   * month, up to {@code upTo} (not beyond the lease end). Drafts and unknown leases get none.
   * Publishes a {@link LedgerChangedEvent} per generated month.
   *
   * @return the number of months generated
   */
  @Transactional
  public int generateFor(long leaseId, YearMonth upTo) {
    LeaseSummary lease = leases.findById(leaseId).orElse(null);
    if (lease == null || lease.draft()) {
      return 0;
    }
    YearMonth last = upTo;
    if (lease.endDate() != null && YearMonth.from(lease.endDate()).isBefore(last)) {
      last = YearMonth.from(lease.endDate());
    }
    // Serialises runs for the same lease (scheduler, lease listener) until commit, so they never
    // both insert the same month and collide on uq_charge_monthly.
    lock.lock(leaseId);
    Set<YearMonth> done = new HashSet<>();
    charges
        .monthsWithCharges(leaseId, ChargeOrigin.MONTHLY)
        .forEach(d -> done.add(YearMonth.from(d)));

    int generated = 0;
    YearMonth first = YearMonth.from(lease.startDate());
    if (first.isBefore(chargesFrom)) {
      first = chargesFrom;
    }
    for (YearMonth month = first; !month.isAfter(last); month = month.plusMonths(1)) {
      if (done.contains(month)) {
        continue;
      }
      Map<ChargeType, Money> amounts =
          MonthlyCharges.amounts(month, leases.rentComponentsFor(leaseId, month));
      if (amounts.isEmpty()) {
        continue; // no condition period in this month: nothing to charge
      }
      LocalDate dueDate = MonthlyCharges.dueDate(month, lease.startDate());
      for (Map.Entry<ChargeType, Money> entry : amounts.entrySet()) {
        charges.save(Charge.monthly(leaseId, month, dueDate, entry.getKey(), entry.getValue()));
      }
      events.publishEvent(new LedgerChangedEvent(leaseId, month));
      generated++;
    }
    if (generated > 0) {
      allocation.reallocate(leaseId); // a credit settles the new charges (UC-07 3a)
    }
    return generated;
  }

  /**
   * Leases that may need charges up to {@code upTo}: every non-draft lease that started by then,
   * ended ones included (catch-up of months a downtime missed).
   */
  @Transactional(readOnly = true)
  public List<Long> leasesUpTo(YearMonth upTo) {
    return leases.activeLeasesIn(DateRange.of(BEGINNING, upTo.atEndOfMonth())).stream()
        .map(LeaseSummary::id)
        .toList();
  }

  /** Logs the result of a run; kept here so the job stays free of logic. */
  void logRun(YearMonth upTo, int leaseCount, int months, int failures) {
    if (failures > 0) {
      log.warn(
          "Monthly charges up to {}: {} months for {} leases, {} leases failed (retried next run)",
          upTo,
          months,
          leaseCount,
          failures);
    } else {
      log.info("Monthly charges up to {}: {} months for {} leases", upTo, months, leaseCount);
    }
  }
}
