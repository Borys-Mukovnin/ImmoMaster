package de.immomaster.common.period;

import de.immomaster.common.DateRange;
import java.time.LocalDate;

/**
 * Port: answers whether a day of a property belongs to a released or closed settlement period
 * (F-46, BR-08). Reopening by an administrator unlocks it again. Implemented by settlement; used by
 * lease, ledger and costs to reject changes inside a released period (overview.md §3, dependency
 * inversion).
 *
 * <p>Tests of the using modules can use {@link #none()}.
 */
public interface SettlementLock {

  /**
   * Returns whether the day lies in a released or closed settlement period of the property.
   *
   * @param propertyId the property
   * @param date the day that would be changed
   * @return true if changes for this day are no longer allowed
   */
  boolean isLocked(long propertyId, LocalDate date);

  /**
   * Returns whether any day of the range lies in a released or closed settlement period of the
   * property.
   *
   * @param propertyId the property
   * @param range the days that would be changed; may be open-ended
   * @return true if at least one day is locked
   */
  boolean isLocked(long propertyId, DateRange range);

  /**
   * Rejects a change for the day if it lies in a released or closed period.
   *
   * @param propertyId the property
   * @param date the day that would be changed
   * @throws SettlementPeriodLockedException if the day is locked
   */
  default void assertNotLocked(long propertyId, LocalDate date) {
    if (isLocked(propertyId, date)) {
      throw new SettlementPeriodLockedException();
    }
  }

  /**
   * Rejects a change for the range if any of its days lies in a released or closed period.
   *
   * @param propertyId the property
   * @param range the days that would be changed
   * @throws SettlementPeriodLockedException if a day is locked
   */
  default void assertNotLocked(long propertyId, DateRange range) {
    if (isLocked(propertyId, range)) {
      throw new SettlementPeriodLockedException();
    }
  }

  /**
   * Returns an implementation that never locks, for tests of the using modules.
   *
   * @return a lock that always answers false
   */
  static SettlementLock none() {
    return new SettlementLock() {
      @Override
      public boolean isLocked(long propertyId, LocalDate date) {
        return false;
      }

      @Override
      public boolean isLocked(long propertyId, DateRange range) {
        return false;
      }
    };
  }
}
