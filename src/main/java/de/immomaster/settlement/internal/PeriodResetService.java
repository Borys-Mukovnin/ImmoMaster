package de.immomaster.settlement.internal;

import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resets CALCULATED settlement periods to OPEN when their input data changes, and discards their
 * results (spec 2.3.3: "jede Datenänderung setzt zurück auf OFFEN"). OPEN periods stay OPEN;
 * RELEASED and CLOSED periods are locked (F-46) and never touched by input changes; only an
 * administrator's reopen ({@link #resetToOpen}) brings them back. Because only CALCULATED periods
 * are reset on input changes, handling the same change twice has no further effect (idempotent).
 * Each input change first waits for running calculations ({@link CalculationLock}), so a period
 * calculated from the old data is seen as CALCULATED and reset.
 *
 * <p>Runs without a user (called from event listeners), so it has no {@code @PreAuthorize}; the
 * reopen checks the administrator role in {@link SettlementReleaseServiceImpl}.
 */
@Service
@Transactional
class PeriodResetService {

  private static final LocalDate NO_END = LocalDate.of(9999, 12, 31);

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final SettlementLineRepository lines;
  private final CalculationLock lock;
  private final EntityManager em;

  PeriodResetService(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      SettlementLineRepository lines,
      CalculationLock lock,
      EntityManager em) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.lines = lines;
    this.lock = lock;
    this.em = em;
  }

  /**
   * Cost data of a property and settlement year changed (CostDataChangedEvent).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the number of periods reset (0 or 1)
   */
  int costDataChanged(long propertyId, int year) {
    lock.forInputChange();
    return reset(
        periods
            .findByPropertyIdAndYear(propertyId, year)
            .filter(p -> p.getStatus() == SettlementStatus.CALCULATED)
            .stream()
            .toList());
  }

  /**
   * A lease changed from a day on (LeaseChangedEvent): every CALCULATED period of its property that
   * ends on or after that day is affected, and so is every CALCULATED period that already contains
   * a settlement of the lease (its units may have moved to another property, or it may have none).
   *
   * @param leaseId the lease
   * @param propertyId the lease's property, or null
   * @param affectedFrom the first day whose figures may have changed
   * @return the number of periods reset
   */
  int leaseChanged(long leaseId, Long propertyId, LocalDate affectedFrom) {
    lock.forInputChange();
    Map<Long, SettlementPeriod> affected = new LinkedHashMap<>();
    periods
        .findWithLeaseOverlapping(leaseId, SettlementStatus.CALCULATED, affectedFrom, NO_END)
        .forEach(p -> affected.put(p.getId(), p));
    if (propertyId != null) {
      periods
          .findByPropertyAndStatusEndingFrom(propertyId, SettlementStatus.CALCULATED, affectedFrom)
          .forEach(p -> affected.putIfAbsent(p.getId(), p));
    }
    return reset(List.copyOf(affected.values()));
  }

  /**
   * Charges or allocations of a lease changed for a month (LedgerChangedEvent): the prepayments of
   * the lease's party settlement in every CALCULATED period covering that month may be outdated
   * (F-43).
   *
   * @param leaseId the lease
   * @param month the month
   * @return the number of periods reset
   */
  int ledgerChanged(long leaseId, YearMonth month) {
    lock.forInputChange();
    return reset(
        periods.findWithLeaseOverlapping(
            leaseId, SettlementStatus.CALCULATED, month.atDay(1), month.atEndOfMonth()));
  }

  /**
   * The master data of a property or one of its rental units changed (PropertyChangedEvent,
   * RentalUnitChangedEvent), e.g. the heating consumption share, the base cost key, the fuel type
   * or a living area. These have no validity date, so every CALCULATED period of the property is
   * affected.
   *
   * @param propertyId the property
   * @return the number of periods reset
   */
  int masterDataChanged(long propertyId) {
    lock.forInputChange();
    return reset(
        periods.findByPropertyIdAndStatusOrderByYearAsc(propertyId, SettlementStatus.CALCULATED));
  }

  /**
   * Sets a period back to OPEN and discards its results: after an input data change (CALCULATED) or
   * when an administrator reopens it (RELEASED or CLOSED, F-46). The transition is checked.
   *
   * @param period the period
   * @throws de.immomaster.common.error.BusinessException if the period may not go back to OPEN
   */
  void resetToOpen(SettlementPeriod period) {
    PeriodStatusTransitions.require(period.getStatus(), SettlementStatus.OPEN);
    // entity deletes (not bulk queries), so Envers records them (F-81); lines first (FK)
    lines.deleteAll(lines.findByPeriodId(period.getId()));
    partySettlements.deleteAll(
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()));
    PeriodStatusTransitions.change(period, SettlementStatus.OPEN);
  }

  private int reset(List<SettlementPeriod> affected) {
    int count = 0;
    // in ID order, so two resets lock the same periods in the same order
    for (SettlementPeriod period :
        affected.stream().sorted(Comparator.comparing(SettlementPeriod::getId)).toList()) {
      if (lockIfStillCalculated(period)) {
        resetToOpen(period);
        count++;
      }
    }
    return count;
  }

  /**
   * Locks the period and reads it again. A release that is going on at the same moment is waited
   * for; the period is then RELEASED and stays untouched (F-46), instead of failing this reset on
   * its version and leaving the input change unhandled.
   */
  private boolean lockIfStillCalculated(SettlementPeriod period) {
    try {
      em.refresh(period, LockModeType.PESSIMISTIC_WRITE);
    } catch (EntityNotFoundException e) {
      return false; // deleted meanwhile
    }
    return period.getStatus() == SettlementStatus.CALCULATED;
  }
}
