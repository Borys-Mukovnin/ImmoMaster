package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Fuel deliveries, stock readings and the FIFO valuation per year (F-33, R-08, E-08).
 *
 * <p>Conventions:
 *
 * <ul>
 *   <li>The stock read on 31.12. of a year is that year's closing stock and the next year's opening
 *       stock. Deliveries count for the calendar year of their delivery date; several deliveries on
 *       the same day are taken in the order they were entered.
 *   <li>Only the very first stock reading of a property (on 31.12.) is valued by hand. Every later
 *       opening value is the previous year's FIFO closing value, calculated on the fly — so a
 *       change in an earlier year always flows into the following years ("automatisch", F-33).
 *   <li>A change with effect in a year also changes all following years (their opening stock), so
 *       it is rejected if any of those years lies in a released settlement period (BR-08).
 * </ul>
 */
public interface FuelService {

  /**
   * Records a fuel delivery.
   *
   * @param propertyId the property
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, &gt; 0, at most 3 decimal places
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount in whole cents, ≥ 0
   * @return the ID of the delivery
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the delivery date or a
   *     later day lies in a released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if a value is invalid
   */
  long recordDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount);

  /**
   * Records or replaces the stock reading of a property at a reference date.
   *
   * @param propertyId the property
   * @param readingDate the reference date, usually 31.12.
   * @param quantity the stock quantity, ≥ 0, at most 3 decimal places
   * @param capacity the tank capacity (&gt; 0); null keeps the capacity stored for this reading.
   *     The stock must not exceed it.
   * @param determinationMethod how the stock was determined (e.g. "MESSUNG"), may be null
   * @param value the stock value; only allowed for the first reading of a property on 31.12. (the
   *     first opening stock). Null keeps a value entered before.
   * @return the ID of the reading
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the reading date or a
   *     later day lies in a released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if a value is invalid, the stock exceeds
   *     the capacity, or a closing stock would mean negative consumption
   */
  long recordStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value);

  /**
   * Returns the deliveries of a year.
   *
   * @param propertyId the property
   * @param year the calendar year of the delivery dates
   * @return oldest first, in the order entered on the same day (FIFO, R-08)
   */
  List<FuelDeliveryDetails> deliveries(long propertyId, int year);

  /**
   * Returns the stock readings that matter for a year: from 31.12. of the previous year (the
   * opening stock) to 31.12. of the year (the closing stock).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return ordered by reading date
   */
  List<FuelStockReadingDetails> stockReadings(long propertyId, int year);

  /**
   * Changes a delivery. The same checks as {@link #recordDelivery} apply, for the old and the new
   * delivery date.
   *
   * @param propertyId the property the delivery must belong to
   * @param id the delivery
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, &gt; 0, at most 3 decimal places
   * @param unit the unit
   * @param amount the invoice amount in whole cents, ≥ 0
   * @param expectedVersion the version read before (F-85)
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the old or new date or a
   *     later day lies in a released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if the delivery does not exist (for this
   *     property) or a value is invalid
   * @throws org.springframework.dao.OptimisticLockingFailureException if it was changed meanwhile
   */
  void updateDelivery(
      long propertyId,
      long id,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount,
      long expectedVersion);

  /**
   * Deletes a delivery.
   *
   * @param propertyId the property the delivery must belong to
   * @param id the delivery
   * @param expectedVersion the version read before (F-85)
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if its date or a later day
   *     lies in a released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if the delivery does not exist for this
   *     property
   * @throws org.springframework.dao.OptimisticLockingFailureException if it was changed meanwhile
   */
  void deleteDelivery(long propertyId, long id, long expectedVersion);

  /**
   * Calculates the fuel costs of a year. Nothing is stored; the opening value is derived from the
   * previous years.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the result, or empty if the property has no fuel data in that year
   * @throws de.immomaster.common.error.BusinessException if a stock reading on 31.12. is missing,
   *     the first opening stock has no value, or the values do not add up
   */
  Optional<FuelCosts> fuelCosts(long propertyId, int year);
}
