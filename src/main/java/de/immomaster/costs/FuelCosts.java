package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Fuel consumption and fuel costs of a property and year per FIFO (F-33, R-08, E-08).
 *
 * <p>The closing value is rounded to cents, because it is carried over as the next year's opening
 * value (as in the Excel solution, 3,273.88 €). The fuel costs use the same rounded value, so the
 * costs of consecutive years add up exactly to opening value plus deliveries (R-12: rounding on
 * booking).
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param openingQuantity stock at the start of the year (closing stock of the previous year)
 * @param openingValue value of the opening stock
 * @param deliveredQuantity sum of the deliveries in the year
 * @param deliveredAmount sum of the delivery amounts
 * @param closingQuantity stock read at 31.12.
 * @param closingValue value of the closing stock per FIFO, rounded to cents: assigned backwards to
 *     the latest deliveries at their unit price, the rest to the opening stock at its average price
 * @param consumption opening + delivered − closing quantity
 * @param fuelCosts opening value + delivered amount − closing value
 */
public record FuelCosts(
    long propertyId,
    int year,
    BigDecimal openingQuantity,
    Money openingValue,
    BigDecimal deliveredQuantity,
    Money deliveredAmount,
    BigDecimal closingQuantity,
    Money closingValue,
    BigDecimal consumption,
    Money fuelCosts) {

  /**
   * Validates the record.
   *
   * @throws IllegalArgumentException if the quantities or the costs do not add up per R-08
   */
  public FuelCosts {
    Objects.requireNonNull(openingQuantity, "openingQuantity");
    Objects.requireNonNull(openingValue, "openingValue");
    Objects.requireNonNull(deliveredQuantity, "deliveredQuantity");
    Objects.requireNonNull(deliveredAmount, "deliveredAmount");
    Objects.requireNonNull(closingQuantity, "closingQuantity");
    Objects.requireNonNull(closingValue, "closingValue");
    Objects.requireNonNull(consumption, "consumption");
    Objects.requireNonNull(fuelCosts, "fuelCosts");
    if (openingQuantity.add(deliveredQuantity).subtract(closingQuantity).compareTo(consumption)
        != 0) {
      throw new IllegalArgumentException("consumption must be opening + delivered − closing");
    }
    if (!openingValue.plus(deliveredAmount).minus(closingValue).equals(fuelCosts)) {
      throw new IllegalArgumentException("fuel costs must be opening + delivered − closing value");
    }
  }
}
