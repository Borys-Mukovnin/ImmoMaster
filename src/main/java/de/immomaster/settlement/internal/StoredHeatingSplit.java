package de.immomaster.settlement.internal;

import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.HeatingCostSplit;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.math.BigDecimal;

/**
 * The heating cost split (R-07) a period was calculated with. Stored because the consumption share
 * and the base-cost key of the property, and the fuel and heating costs, can change after a
 * release, while the results and their letters must not (F-46). The other amounts of the split
 * follow from these four values.
 */
@Embeddable
public class StoredHeatingSplit {

  @Column(name = "heating_fuel_costs", precision = 24, scale = 10)
  private Money fuelCosts;

  @Column(name = "heating_ancillary_costs", precision = 24, scale = 10)
  private Money ancillaryCosts;

  @Column(name = "heating_consumption_share", precision = 5, scale = 2)
  private BigDecimal consumptionShare;

  @Enumerated(EnumType.STRING)
  @Column(name = "heating_base_cost_key", length = 3)
  private AllocationMethod baseCostKey;

  protected StoredHeatingSplit() {}

  /**
   * The split as stored. Fails instead of letting the database round a value, because the letters
   * would then show a different split than the results were calculated with.
   *
   * @throws IllegalArgumentException if a value has more decimals than its column
   */
  static StoredHeatingSplit of(HeatingCostSplit split) {
    StoredHeatingSplit stored = new StoredHeatingSplit();
    stored.fuelCosts = fitting(split.fuelCosts(), "fuel costs");
    stored.ancillaryCosts = fitting(split.heatingAncillaryCosts(), "ancillary costs");
    stored.consumptionShare = split.heatingConsumptionShare();
    if (stored.consumptionShare.stripTrailingZeros().scale() > 2) {
      throw new IllegalArgumentException(
          "consumption share " + stored.consumptionShare + " has more than 2 decimals");
    }
    stored.baseCostKey = split.baseCostAllocationKey();
    return stored;
  }

  private static Money fitting(Money value, String name) {
    if (value.amount().stripTrailingZeros().scale() > Money.INTERMEDIATE_SCALE) {
      throw new IllegalArgumentException(
          "heating "
              + name
              + " "
              + value.amount().toPlainString()
              + " has more than "
              + Money.INTERMEDIATE_SCALE
              + " decimals");
    }
    return value;
  }

  HeatingCostSplit toSplit(long propertyId, int year) {
    return HeatingCostSplit.of(
        propertyId, year, fuelCosts, ancillaryCosts, consumptionShare, baseCostKey);
  }
}
