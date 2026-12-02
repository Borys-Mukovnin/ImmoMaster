package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import de.immomaster.costs.FuelCosts;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * FIFO valuation of the fuel stock (R-08, E-08). Pure calculation, no database access.
 *
 * <p>Consumption = opening stock + Σ delivered quantities − closing stock. The closing stock is
 * assigned backwards to the latest deliveries at their unit price, the rest to the opening stock at
 * value_A / quantity_A. Fuel costs = value_A + Σ delivery amounts − closing value. Intermediate
 * values are not rounded (R-12).
 */
final class FifoValuation {

  /** One delivery as input: quantity &gt; 0 and its invoice amount. */
  record Delivery(BigDecimal quantity, Money amount) {

    Delivery {
      Objects.requireNonNull(quantity, "quantity");
      Objects.requireNonNull(amount, "amount");
      if (quantity.signum() <= 0) {
        throw new IllegalArgumentException("delivered quantity must be > 0: " + quantity);
      }
    }
  }

  private FifoValuation() {}

  /**
   * Values one year.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param openingQuantity opening stock quantity, ≥ 0
   * @param openingValue opening stock value
   * @param deliveries the deliveries of the year, oldest first
   * @param closingQuantity closing stock quantity, ≥ 0
   * @return consumption, closing value and fuel costs
   * @throws IllegalArgumentException if the closing stock is larger than opening stock plus
   *     deliveries (negative consumption)
   */
  static FuelCosts value(
      long propertyId,
      int year,
      BigDecimal openingQuantity,
      Money openingValue,
      List<Delivery> deliveries,
      BigDecimal closingQuantity) {
    BigDecimal deliveredQuantity =
        deliveries.stream().map(Delivery::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    Money deliveredAmount = Money.sum(deliveries.stream().map(Delivery::amount).toList());
    BigDecimal consumption = openingQuantity.add(deliveredQuantity).subtract(closingQuantity);
    if (consumption.signum() < 0) {
      throw new IllegalArgumentException(
          "closing stock " + closingQuantity + " exceeds opening stock plus deliveries");
    }

    // Closing stock comes from the latest deliveries first, the rest from the opening stock.
    BigDecimal remaining = closingQuantity;
    Money closingValue = Money.ZERO;
    for (int i = deliveries.size() - 1; i >= 0 && remaining.signum() > 0; i--) {
      Delivery delivery = deliveries.get(i);
      BigDecimal taken = remaining.min(delivery.quantity());
      closingValue =
          closingValue.plus(delivery.amount().times(taken).dividedBy(delivery.quantity()));
      remaining = remaining.subtract(taken);
    }
    if (remaining.signum() > 0) {
      closingValue = closingValue.plus(openingValue.times(remaining).dividedBy(openingQuantity));
    }
    // Rounded once, because it is carried over as next year's opening value (see FuelCosts).
    closingValue = closingValue.rounded();

    return new FuelCosts(
        propertyId,
        year,
        openingQuantity,
        openingValue,
        deliveredQuantity,
        deliveredAmount,
        closingQuantity,
        closingValue,
        consumption,
        openingValue.plus(deliveredAmount).minus(closingValue));
  }
}
