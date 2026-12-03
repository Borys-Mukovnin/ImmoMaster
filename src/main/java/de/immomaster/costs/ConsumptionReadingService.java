package de.immomaster.costs;

import java.util.List;

/**
 * Manual entry of consumption values (Verbrauchswerte, F-36) from the metering service's statement:
 * one value per settlement year, consumption-based allocation key (WVZ) and user. A user is a lease
 * unit that was in use in the year, or a rental unit for its vacancy (E-10). The CSV import follows
 * in R2 (S-05). Reading is open to all roles; ADMIN and CLERK may save.
 */
public interface ConsumptionReadingService {

  /** The allocation key of the heating consumption costs (R-07). */
  String HEATING_CONSUMPTION_KEY = "WVZ";

  /**
   * Returns the users that need a value for the year, with the value recorded so far: every lease
   * unit of the property in use on at least one day of the year, then every rental unit with
   * vacancy within its rentable from/until in the year (like the settlement engine). Only these can
   * be saved. Stored values of users that no longer exist follow, marked {@link
   * ConsumptionSlot#outdated()}, so they can be removed.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param allocationKeyCode the consumption-based allocation key, e.g. {@value
   *     #HEATING_CONSUMPTION_KEY}
   * @return ordered by unit code, lease units before the vacancy of the same unit; empty for a
   *     property without units
   * @throws de.immomaster.common.error.BusinessException with a German message if the key does not
   *     exist or is not consumption-based
   */
  List<ConsumptionSlot> slots(long propertyId, int year, String allocationKeyCode);

  /**
   * Saves the values of one form submit (bulk save for a property and year). A value replaces the
   * stored one of the same user; a null value removes it, also for an outdated value. Users not
   * given are left as they are. Publishes {@link CostDataChangedEvent} once if anything changed.
   *
   * @param propertyId the property
   * @param year the settlement year (2000–2100)
   * @param allocationKeyCode the consumption-based allocation key
   * @param readings the values, at most one per user
   * @throws de.immomaster.common.error.BusinessException with a German message if the property or
   *     key does not exist, the key is not consumption-based, a user is not one of {@link #slots},
   *     a user is given twice, or a value is negative or has more than 10 decimal places or 14
   *     digits before the decimal point
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the year is in a
   *     released settlement period (BR-08, F-46)
   */
  void saveReadings(
      long propertyId, int year, String allocationKeyCode, List<ConsumptionReadingData> readings);

  /**
   * Like {@link #saveReadings(long, int, String, List)}, but only if the stored values are still
   * the ones the user started from (F-85).
   *
   * @param propertyId the property
   * @param year the settlement year (2000–2100)
   * @param allocationKeyCode the consumption-based allocation key
   * @param readings the values, at most one per user
   * @param seen the values the form was loaded with, for the users in {@code readings}; null =
   *     there was no value
   * @throws org.springframework.dao.OptimisticLockingFailureException if one of them was changed
   *     meanwhile; nothing is saved then
   */
  void saveReadings(
      long propertyId,
      int year,
      String allocationKeyCode,
      List<ConsumptionReadingData> readings,
      List<ConsumptionReadingData> seen);
}
