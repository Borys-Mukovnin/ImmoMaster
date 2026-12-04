package de.immomaster.settlement;

import de.immomaster.common.DateRange;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Settlement periods per property and year (F-40).
 *
 * <p>A period starts OPEN. Its status then moves only forward, OPEN → CALCULATED → RELEASED →
 * CLOSED, through the settlement workflow (calculation, release, letters); it cannot be set
 * directly. Any change to its input data (costs, leases, ledger) resets a CALCULATED period to OPEN
 * and discards its results (spec 2.3.3). RELEASED and CLOSED periods are locked (F-46).
 */
public interface SettlementService {

  /**
   * Creates the OPEN settlement period of a property for a year, covering the calendar year (R-01
   * default).
   *
   * @param propertyId the property
   * @param year the settlement year (2000–2100)
   * @return the ID of the new period
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist, the year is out of range or the property already has a period for the year
   */
  long createPeriod(long propertyId, int year);

  /**
   * Returns one period.
   *
   * @param periodId the period
   * @return the period, or empty if it does not exist
   */
  Optional<SettlementPeriodSummary> findPeriod(long periodId);

  /**
   * Returns the period of a property and year.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the period, or empty if none was created
   */
  Optional<SettlementPeriodSummary> findPeriod(long propertyId, int year);

  /**
   * Returns all periods of a property, newest year first.
   *
   * @param propertyId the property
   * @return the periods; empty if there are none
   */
  List<SettlementPeriodSummary> periodsOf(long propertyId);

  /**
   * Returns the day the last settlement of a lease was released, for the retention period of former
   * tenants (E-11: anonymized 24 months after the later of lease end and this release; F-82, T-24).
   *
   * <p>Considered are the RELEASED and CLOSED periods of the property that overlap the lease. Of
   * those, the latest release counts, so a period that was reopened and released again counts with
   * its new release day. The day is the release instant in Europe/Berlin.
   *
   * @param propertyId the lease's property
   * @param leasePeriod the lease's term; may be open-ended
   * @return the release day, or empty if no overlapping period was released yet
   */
  Optional<LocalDate> lastReleaseDate(long propertyId, DateRange leasePeriod);

  /**
   * Returns whether a lease still takes part in a settlement that is not finished, so the deletion
   * run must leave it alone (F-82: "offene Perioden bleiben unberührt").
   *
   * <p>True if the lease has no end, if a period of the property that overlaps the lease is OPEN or
   * CALCULATED, or if no period of the property covers the lease's last day yet (its final year was
   * not settled). Leases that ended before the property's first settlement period therefore stay
   * "open" until such a period is released; that is the safe side for retention. A year inside the
   * lease without any period does not count as open: E-11 only depends on the last settlement.
   *
   * @param propertyId the lease's property
   * @param leasePeriod the lease's term; may be open-ended
   * @return true if the lease must not be anonymized yet
   */
  boolean hasOpenPeriod(long propertyId, DateRange leasePeriod);

  /**
   * Waits for running calculations and keeps new ones from starting until the caller's transaction
   * ends (spec 2.3.3). For a module that changes calculation input without publishing an input
   * event, e.g. a system parameter: call it first, then check that no period is CALCULATED and
   * change the input in the same transaction. A run has then either committed before (and its
   * period is seen as CALCULATED) or starts after the commit and reads the new input.
   *
   * <p>Call it before the transaction writes anything, keep the transaction short (new runs wait
   * until it ends) and use the default isolation READ COMMITTED, so the check after the wait sees
   * what the runs committed. Waits without a timeout for running calculations.
   *
   * @throws org.springframework.transaction.IllegalTransactionStateException if there is no
   *     transaction
   */
  void holdCalculations();
}
