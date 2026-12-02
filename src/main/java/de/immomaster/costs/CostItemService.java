package de.immomaster.costs;

import java.util.List;
import java.util.Optional;

/**
 * Maintains the cost items of a property and settlement year (Kostenpositionen, F-31): add, change,
 * end, delete and copy from the previous year.
 *
 * <p>Every write is rejected if the settlement year of the property lies in a released or closed
 * period (BR-08, F-46), and every successful write publishes a {@link CostDataChangedEvent} for the
 * property and year. Within one property and year, a cost item is identified by its cost type and
 * name (ignoring case); there are no two items with the same cost type and name.
 */
public interface CostItemService {

  /**
   * Returns the cost items of a property and year for editing, ordered by name.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the items; empty if there are none
   */
  List<CostItemDetails> findByPropertyAndYear(long propertyId, int year);

  /**
   * Returns one cost item for editing.
   *
   * @param id the cost item
   * @return the item, or empty if it does not exist
   */
  Optional<CostItemDetails> findById(long id);

  /**
   * Adds a cost item to a property and year. The allocation factor defaults to 1.0.
   *
   * @param propertyId the property
   * @param year the settlement year (2000–2100)
   * @param data the item's fields
   * @return the ID of the new item
   * @throws de.immomaster.common.error.BusinessException with a German message if a field is
   *     invalid, the property, cost type or allocation key does not exist, or the year already has
   *     an item with this cost type and name
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the year is in a
   *     released or closed period
   */
  long create(long propertyId, int year, CostItemData data);

  /**
   * Changes the fields of a cost item. Property and year never change.
   *
   * @param id the cost item
   * @param data the new fields
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the item does not
   *     exist or a field is invalid (as for {@link #create})
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the item's year is
   *     locked
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     item in the meantime
   */
  void update(long id, CostItemData data, long expectedVersion);

  /**
   * Ends a cost item for its year, or takes that back. An ended item is still settled in its year
   * but is not copied into the next year by {@link #copyFromPreviousYear}.
   *
   * @param id the cost item
   * @param ended true to end it, false to take the end back
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the item does not
   *     exist
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the item's year is
   *     locked
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     item in the meantime
   */
  void setEnded(long id, boolean ended, long expectedVersion);

  /**
   * Deletes a cost item that has no invoices. Items with invoices must be ended instead.
   *
   * @param id the cost item
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the item does not
   *     exist or has invoices
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the item's year is
   *     locked
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     item in the meantime
   */
  void delete(long id, long expectedVersion);

  /**
   * Copies all items of the previous year that are not ended into the year, without invoices. Items
   * that already exist in the year (same cost type and name) are skipped, so the copy can be
   * repeated safely.
   *
   * @param propertyId the property
   * @param year the year to copy into; items come from {@code year - 1}
   * @return the number of copied items; 0 if there was nothing to copy
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist or the year is out of range
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the year is locked
   */
  int copyFromPreviousYear(long propertyId, int year);
}
