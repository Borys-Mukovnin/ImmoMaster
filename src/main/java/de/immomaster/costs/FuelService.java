package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Fuel deliveries, stock readings and the FIFO valuation per year (F-33, R-08, E-08).
 *
 * <p>Convention: the stock read on 31.12. of a year is that year's closing stock and the next
 * year's opening stock. Deliveries count for the calendar year of their delivery date. The very
 * first opening stock of a property is entered with its value; later opening values come from
 * {@link #valuateYear} of the previous year.
 */
public interface FuelService {

  /**
   * Records a fuel delivery.
   *
   * @param propertyId the property
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, &gt; 0
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount in whole cents, ≥ 0
   * @return the ID of the delivery
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the delivery date lies
   *     in a released settlement period (BR-08)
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
   * @param quantity the stock quantity, ≥ 0
   * @param capacity the tank capacity, may be null; the stock must not exceed it
   * @param determinationMethod how the stock was determined (e.g. "MESSUNG"), may be null
   * @param value the stock value, only for the very first opening stock; null otherwise
   * @return the ID of the reading
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the reading date lies in
   *     a released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if a value is invalid
   */
  long recordStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value);

  /**
   * Calculates the fuel costs of a year without storing anything.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the result, or empty if the property has no fuel data in that year
   * @throws de.immomaster.common.error.BusinessException if the opening or closing stock is missing
   *     or the values do not add up (e.g. negative consumption)
   */
  Optional<FuelCosts> fuelCosts(long propertyId, int year);

  /**
   * Calculates the fuel costs of a year and stores the closing value (rounded to cents) on the
   * reading of 31.12., so it becomes the next year's opening stock (F-33).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the result
   * @throws de.immomaster.common.error.BusinessException if the data is incomplete or invalid
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if 31.12. of the year lies
   *     in a released settlement period
   */
  FuelCosts valuateYear(long propertyId, int year);
}
