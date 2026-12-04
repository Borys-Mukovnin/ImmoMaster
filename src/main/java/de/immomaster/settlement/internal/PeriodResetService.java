package de.immomaster.settlement.internal;

import de.immomaster.settlement.SettlementStatus;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

  private static final Logger LOG = LoggerFactory.getLogger(PeriodResetService.class);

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
    deleteResults(period.getId());
    PeriodStatusTransitions.change(period, SettlementStatus.OPEN);
  }

  /**
   * Deletes the results as entities (not with bulk queries), so Envers records them (F-81); lines
   * first (FK). The deletes and their audit rows are written in JDBC batches (NF-22, T-30): one
   * statement per row would cost a round trip each, about 1,000 for a property with 50 parties.
   */
  private void deleteResults(long periodId) {
    ResultBatching.forCurrentTransaction(em);
    lines.deleteAll(lines.findByPeriodId(periodId));
    partySettlements.deleteAll(
        partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId));
    // Flushes the whole session, on purpose: the party settlements are versioned, so a concurrent
    // run that already deleted or replaced them makes this delete fail here. Going through the
    // repository turns that into OptimisticLockingFailureException, which the web layer shows as
    // a flash message. The #264 guard (lockStillCalculated in reset) still decides which periods
    // are reset at all; this flush only covers a second calculation run of the same period.
    partySettlements.flush();
  }

  private int reset(List<SettlementPeriod> affected) {
    if (affected.isEmpty()) {
      return 0;
    }
    List<SettlementPeriod> byId =
        affected.stream().sorted(Comparator.comparing(SettlementPeriod::getId)).toList();
    Set<Long> stillCalculated = lockStillCalculated(byId);
    int count = 0;
    for (SettlementPeriod period : byId) {
      if (stillCalculated.contains(period.getId())) {
        em.refresh(period); // locked by this transaction: it exists and nobody else changes it
        resetToOpen(period);
        count++;
      } else {
        warnIfReleasedMeanwhile(period.getId());
      }
    }
    return count;
  }

  /**
   * Locks the periods that are still CALCULATED and returns their IDs. A release of one of them
   * going on at this moment is waited for; PostgreSQL then checks the condition again on the
   * committed row, so a period released or deleted meanwhile drops out instead of failing this
   * reset on its version. Rows are locked in a fixed (ID) order, which keeps lock waits predictable
   * should anything else ever lock several periods.
   */
  private Set<Long> lockStillCalculated(List<SettlementPeriod> candidates) {
    List<?> ids =
        em.createNativeQuery(
                "SELECT id FROM settlement_period WHERE id IN (:ids) AND status = 'CALCULATED'"
                    + " ORDER BY id FOR UPDATE")
            .setParameter("ids", candidates.stream().map(SettlementPeriod::getId).toList())
            .getResultList();
    return ids.stream().map(id -> ((Number) id).longValue()).collect(Collectors.toSet());
  }

  /**
   * Decision on #264 (Q1 = B): an input change that commits while a release of the same period runs
   * is not in the released results. For R1 this window is accepted and logged where it can be seen,
   * so an administrator can reopen and recalculate the period (F-46). Best effort only: if the
   * release had already committed when the reset looked for CALCULATED periods, the period is no
   * candidate and nothing is logged (decision 2026-12-07-settlement-release-during-input-change).
   */
  private void warnIfReleasedMeanwhile(long periodId) {
    List<?> status =
        em.createNativeQuery("SELECT status FROM settlement_period WHERE id = :id")
            .setParameter("id", periodId)
            .getResultList();
    if (status.isEmpty()) {
      return; // deleted meanwhile
    }
    Object now = status.getFirst();
    if (!SettlementStatus.OPEN.name().equals(now)
        && !SettlementStatus.CALCULATED.name().equals(now)) {
      LOG.warn(
          "Settlement period {} became {} while the reset of an input change waited for it; its"
              + " results do not contain that change. Reopen and recalculate it if the change"
              + " matters (F-46).",
          periodId,
          now);
    }
  }
}
