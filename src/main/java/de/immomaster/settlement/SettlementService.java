package de.immomaster.settlement;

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
}
