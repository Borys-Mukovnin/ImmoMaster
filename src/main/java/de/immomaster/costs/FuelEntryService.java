package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The single deliveries and stock readings behind {@link FuelService}, to list, correct and delete
 * them (F-33). The same rules apply: values are checked with German messages, and a change with
 * effect from a day on is rejected if that day or any later one lies in a released settlement
 * period (BR-08), because it changes the opening stock of all following years. Reading is open to
 * all roles; ADMIN and CLERK may change.
 */
public interface FuelEntryService {

  /**
   * Returns the deliveries of a calendar year.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return oldest first, in the order used for the FIFO valuation
   */
  List<FuelDeliveryDetails> deliveries(long propertyId, int year);

  /**
   * Returns the unit of the fuel quantities in a year, because stock readings have none: the unit
   * of the year's deliveries or, without any, of the latest delivery before or else the next one.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the unit; empty if there is no delivery yet or the year's deliveries differ in it
   */
  Optional<String> unit(long propertyId, int year);

  /**
   * Returns the stock readings that matter for a year: from the opening stock on 31.12. of the
   * previous year to the closing stock on 31.12. of the year.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return oldest first
   */
  List<FuelStockReadingDetails> stockReadings(long propertyId, int year);

  /**
   * Records a delivery. Unlike {@link FuelService#recordDelivery} it rejects one that is already
   * recorded with the same date, supplier, quantity, unit and amount, e.g. after a double click.
   *
   * @param propertyId the property
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, &gt; 0, at most 3 decimal places
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount in whole cents, ≥ 0
   * @return the ID of the delivery
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if a value is invalid or the delivery is
   *     already recorded
   */
  long addDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount);

  /**
   * Corrects a delivery; also its date, then the former and the new year change.
   *
   * @param propertyId the property the delivery must belong to
   * @param id the delivery
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, &gt; 0, at most 3 decimal places
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount in whole cents, ≥ 0
   * @param expectedVersion the version the form was loaded with
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if the property has no such delivery or a
   *     value is invalid
   * @throws org.springframework.dao.OptimisticLockingFailureException if the delivery was changed
   *     meanwhile (F-85)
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
   * Deletes a delivery that was entered by mistake.
   *
   * @param propertyId the property the delivery must belong to
   * @param id the delivery
   * @param expectedVersion the version shown to the user
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if the property has no such delivery
   * @throws org.springframework.dao.OptimisticLockingFailureException if the delivery was changed
   *     meanwhile (F-85)
   */
  void deleteDelivery(long propertyId, long id, long expectedVersion);

  /**
   * Records a stock reading for a day without one. Unlike {@link FuelService#recordStockReading} it
   * never replaces an existing reading.
   *
   * @param propertyId the property
   * @param readingDate the reference date, usually 31.12.
   * @param quantity the stock quantity, ≥ 0, at most 3 decimal places
   * @param capacity the storage capacity (&gt; 0), may be null; the stock must not exceed it
   * @param determinationMethod how the stock was determined, may be null
   * @param value the stock value; only allowed for the first reading of a property on 31.12.
   * @return the ID of the reading
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if a value is invalid, there is a reading
   *     for that day, or a closing stock would mean negative consumption
   */
  long addStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value);

  /**
   * Corrects a stock reading. All values are replaced, so null clears them; the date stays (delete
   * the reading and add it again for another day).
   *
   * @param propertyId the property the reading must belong to
   * @param id the reading
   * @param quantity see {@link #addStockReading}
   * @param capacity see {@link #addStockReading}
   * @param determinationMethod see {@link #addStockReading}
   * @param value see {@link #addStockReading}
   * @param expectedVersion the version the form was loaded with
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if the property has no such reading, a
   *     value is invalid or a closing stock would mean negative consumption
   * @throws org.springframework.dao.OptimisticLockingFailureException if the reading was changed
   *     meanwhile (F-85)
   */
  void updateStockReading(
      long propertyId,
      long id,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value,
      long expectedVersion);

  /**
   * Deletes a stock reading, e.g. one with a wrong date.
   *
   * @param propertyId the property the reading must belong to
   * @param id the reading
   * @param expectedVersion the version shown to the user
   * @throws de.immomaster.common.period.SettlementPeriodLockedException see the class comment
   * @throws de.immomaster.common.error.BusinessException if the property has no such reading
   * @throws org.springframework.dao.OptimisticLockingFailureException if the reading was changed
   *     meanwhile (F-85)
   */
  void deleteStockReading(long propertyId, long id, long expectedVersion);
}
