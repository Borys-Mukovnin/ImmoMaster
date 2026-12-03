package de.immomaster.settlement;

import java.time.LocalDate;
import java.util.List;

/**
 * Deadline monitoring of the settlements (Fristüberwachung, F-47, E-21): a settlement must reach
 * the tenants within 12 months after the end of the settlement period (§ 556 Abs. 3 BGB). Used by
 * reporting for the dashboard alert and the "upcoming dates" box.
 *
 * <p>Read-only and without role check, so scheduled alert jobs can call it without a logged-in
 * user.
 */
public interface SettlementDeadlineService {

  /**
   * Returns the deadlines of all settlements that are not released yet.
   *
   * <p>Contains every OPEN or CALCULATED period, even after its deadline has passed. It also
   * contains a calendar year (R-01) for which no period exists yet, if the year has ended, its
   * deadline has not passed on the reference date and the property had a lease in that year. So the
   * alert cannot be avoided by not creating the period. RELEASED and CLOSED periods are left out.
   *
   * @param propertyId the property, or null for all properties
   * @param referenceDate the day to evaluate, usually today
   * @return the entries ordered by deadline, property and year
   */
  List<SettlementDeadline> deadlines(Long propertyId, LocalDate referenceDate);
}
