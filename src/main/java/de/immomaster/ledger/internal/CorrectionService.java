package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Books retroactive lease changes as corrections (F-11, F-20, BR-08, BR-09; decision
 * 2026-11-30-ledger-retroactive-corrections). MONTHLY charges are never changed: for every month
 * from {@code affectedFrom} on that already has charges, the target per type is recomputed from the
 * lease (same calculation as the monthly charges) and the difference to all booked lines of that
 * month and type is booked as a CORRECTION. Running it twice books nothing new.
 */
@Service
class CorrectionService {

  private static final Logger log = LoggerFactory.getLogger(CorrectionService.class);
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  private final LeaseService leases;
  private final ChargeRepository charges;
  private final MonthlyChargeService monthlyCharges;
  private final AllocationService allocation;
  private final LeaseLock lock;
  private final ApplicationEventPublisher events;
  private final ObjectProvider<SettlementLock> settlementLock;
  private final Clock clock;

  CorrectionService(
      LeaseService leases,
      ChargeRepository charges,
      MonthlyChargeService monthlyCharges,
      AllocationService allocation,
      LeaseLock lock,
      ApplicationEventPublisher events,
      ObjectProvider<SettlementLock> settlementLock,
      ObjectProvider<Clock> clock) {
    this.leases = leases;
    this.charges = charges;
    this.monthlyCharges = monthlyCharges;
    this.allocation = allocation;
    this.lock = lock;
    this.events = events;
    this.settlementLock = settlementLock;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  /**
   * Brings the charges of a lease in line with the lease after a change effective from {@code
   * affectedFrom}: corrections for months that already have charges, then the monthly catch-up for
   * new months (e.g. a later end date), then the allocation.
   *
   * @return the number of correction lines booked
   */
  @Transactional
  public int apply(long leaseId, LocalDate affectedFrom) {
    LeaseSummary lease = leases.findById(leaseId).orElse(null);
    if (lease == null) {
      return 0;
    }
    lock.lock(leaseId);
    LocalDate today = LocalDate.now(clock);
    SettlementLock periods = settlementLock.getIfAvailable(SettlementLock::none);

    // Booked amounts per month and rent type (MONTHLY + CORRECTION, not settlement balances).
    Map<YearMonth, Map<ChargeType, Money>> booked = new TreeMap<>();
    YearMonth from = YearMonth.from(affectedFrom);
    for (Charge charge : charges.findByLease(leaseId)) {
      // Settlement lines (results, closings of open prepayments, #17) are not rent to correct.
      if (charge.getChargeType().isRent()
          && charge.getOrigin() != ChargeOrigin.SETTLEMENT
          && !charge.getMonth().isBefore(from)) {
        booked
            .computeIfAbsent(charge.getMonth(), m -> new EnumMap<>(ChargeType.class))
            .merge(charge.getChargeType(), charge.getAmount(), Money::plus);
      }
    }

    int corrections = 0;
    for (Map.Entry<YearMonth, Map<ChargeType, Money>> entry : booked.entrySet()) {
      YearMonth month = entry.getKey();
      Map<ChargeType, Money> target =
          lease.draft()
              ? Map.of()
              : MonthlyCharges.amounts(month, leases.rentComponentsFor(leaseId, month));
      Set<ChargeType> types = EnumSet.noneOf(ChargeType.class);
      types.addAll(entry.getValue().keySet());
      types.addAll(target.keySet());
      Map<ChargeType, Money> differences = new EnumMap<>(ChargeType.class);
      for (ChargeType type : types) {
        Money difference =
            target
                .getOrDefault(type, Money.ZERO)
                .minus(entry.getValue().getOrDefault(type, Money.ZERO));
        if (!difference.isZero()) {
          differences.put(type, difference);
        }
      }
      if (differences.isEmpty()) {
        continue;
      }
      if (lease.propertyId() != null
          && periods.isLocked(lease.propertyId(), DateRange.ofMonth(month))) {
        // BR-08: lease rejects such changes; this is the safety net.
        log.error(
            "Lease {} changed in {}, which is in a released settlement period: no correction",
            leaseId,
            month);
        continue;
      }
      LocalDate regular = MonthlyCharges.dueDate(month, lease.startDate());
      LocalDate dueDate = today.isAfter(regular) ? today : regular;
      for (Map.Entry<ChargeType, Money> difference : differences.entrySet()) {
        charges.save(
            Charge.correction(leaseId, month, dueDate, difference.getKey(), difference.getValue()));
        corrections++;
      }
      events.publishEvent(new LedgerChangedEvent(leaseId, month));
    }

    monthlyCharges.generateFor(leaseId, monthlyCharges.currentMonth());
    allocation.reallocate(leaseId, corrections > 0);
    return corrections;
  }
}
