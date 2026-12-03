package de.immomaster.settlement.internal;

import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resets CALCULATED settlement periods to OPEN when their input data changes, and discards their
 * results (spec 2.3.3: "jede Datenänderung setzt zurück auf OFFEN"). OPEN periods stay OPEN;
 * RELEASED and CLOSED periods are locked (F-46) and never touched here. Because only CALCULATED
 * periods are reset, handling the same change twice has no further effect (idempotent).
 *
 * <p>Runs without a user (called from event listeners), so it has no {@code @PreAuthorize}.
 */
@Service
@Transactional
class PeriodResetService {

  private static final LocalDate NO_END = LocalDate.of(9999, 12, 31);

  private final SettlementPeriodRepository periods;
  private final PartySettlementRepository partySettlements;
  private final SettlementLineRepository lines;

  PeriodResetService(
      SettlementPeriodRepository periods,
      PartySettlementRepository partySettlements,
      SettlementLineRepository lines) {
    this.periods = periods;
    this.partySettlements = partySettlements;
    this.lines = lines;
  }

  /**
   * Cost data of a property and settlement year changed (CostDataChangedEvent).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the number of periods reset (0 or 1)
   */
  int costDataChanged(long propertyId, int year) {
    return reset(
        periods
            .findByPropertyIdAndYear(propertyId, year)
            .filter(p -> p.getStatus() == SettlementStatus.CALCULATED)
            .stream()
            .toList());
  }

  /**
   * A lease changed from a day on (LeaseChangedEvent): every CALCULATED period of its property that
   * ends on or after that day is affected. Without a property (lease without units), the periods
   * that already contain a settlement of the lease are used.
   *
   * @param leaseId the lease
   * @param propertyId the lease's property, or null
   * @param affectedFrom the first day whose figures may have changed
   * @return the number of periods reset
   */
  int leaseChanged(long leaseId, Long propertyId, LocalDate affectedFrom) {
    if (propertyId == null) {
      return reset(
          periods.findWithLeaseOverlapping(
              leaseId, SettlementStatus.CALCULATED, affectedFrom, NO_END));
    }
    return reset(
        periods.findByPropertyAndStatusEndingFrom(
            propertyId, SettlementStatus.CALCULATED, affectedFrom));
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
    return reset(
        periods.findWithLeaseOverlapping(
            leaseId, SettlementStatus.CALCULATED, month.atDay(1), month.atEndOfMonth()));
  }

  private int reset(List<SettlementPeriod> affected) {
    for (SettlementPeriod period : affected) {
      // entity deletes (not bulk queries), so Envers records them (F-81); lines first (FK)
      lines.deleteAll(lines.findByPeriodId(period.getId()));
      partySettlements.deleteAll(
          partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(period.getId()));
      PeriodStatusTransitions.change(period, SettlementStatus.OPEN);
    }
    return affected.size();
  }
}
