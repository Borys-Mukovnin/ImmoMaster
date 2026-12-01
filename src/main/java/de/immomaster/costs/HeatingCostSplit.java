package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Heating costs of a property and year split into base and consumption costs (F-34, R-07, E-06).
 *
 * <p>Use {@link #of} to create it: the split is calculated there, so base and consumption costs
 * always add up to the heating costs.
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param fuelCosts fuel costs per FIFO (F-33, R-08)
 * @param heatingAncillaryCosts sum of the cost items flagged "Heizkosten"
 * @param heatingCosts H = fuel costs + heating ancillary costs
 * @param consumptionSharePercent v in percent, 50–70 (BR-07)
 * @param baseCostMethod key for the base costs: {@link AllocationMethod#AGT} or {@link
 *     AllocationMethod#NHN}
 * @param baseCosts H × (1 − v), allocated by the base-cost key
 * @param consumptionCosts H × v, allocated by {@link AllocationMethod#WVZ}
 */
public record HeatingCostSplit(
    long propertyId,
    int year,
    Money fuelCosts,
    Money heatingAncillaryCosts,
    Money heatingCosts,
    BigDecimal consumptionSharePercent,
    AllocationMethod baseCostMethod,
    Money baseCosts,
    Money consumptionCosts) {

  /** Lowest allowed consumption share in percent (BR-07). */
  public static final BigDecimal MIN_CONSUMPTION_SHARE = BigDecimal.valueOf(50);

  /** Highest allowed consumption share in percent (BR-07). */
  public static final BigDecimal MAX_CONSUMPTION_SHARE = BigDecimal.valueOf(70);

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  /**
   * Validates the split.
   *
   * @throws IllegalArgumentException if v is outside 50–70 %, the base-cost key is neither AGT nor
   *     NHN, or the parts do not add up
   */
  public HeatingCostSplit {
    Objects.requireNonNull(fuelCosts, "fuelCosts");
    Objects.requireNonNull(heatingAncillaryCosts, "heatingAncillaryCosts");
    Objects.requireNonNull(heatingCosts, "heatingCosts");
    Objects.requireNonNull(baseCosts, "baseCosts");
    Objects.requireNonNull(consumptionCosts, "consumptionCosts");
    requireValidShare(consumptionSharePercent);
    if (baseCostMethod != AllocationMethod.AGT && baseCostMethod != AllocationMethod.NHN) {
      throw new IllegalArgumentException("base-cost key must be AGT or NHN: " + baseCostMethod);
    }
    if (!fuelCosts.plus(heatingAncillaryCosts).equals(heatingCosts)) {
      throw new IllegalArgumentException("heatingCosts must equal fuel + ancillary costs");
    }
    if (!baseCosts.plus(consumptionCosts).equals(heatingCosts)) {
      throw new IllegalArgumentException("base + consumption costs must equal heatingCosts");
    }
  }

  /**
   * Calculates the split per R-07, unrounded (R-12).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param fuelCosts fuel costs per FIFO
   * @param heatingAncillaryCosts sum of heating ancillary cost items
   * @param consumptionSharePercent v in percent, 50–70
   * @param baseCostMethod AGT or NHN
   * @return the split
   * @throws IllegalArgumentException if v is outside 50–70 % or the key is neither AGT nor NHN
   */
  public static HeatingCostSplit of(
      long propertyId,
      int year,
      Money fuelCosts,
      Money heatingAncillaryCosts,
      BigDecimal consumptionSharePercent,
      AllocationMethod baseCostMethod) {
    requireValidShare(consumptionSharePercent);
    Money heatingCosts = fuelCosts.plus(heatingAncillaryCosts);
    Money consumptionCosts = heatingCosts.times(consumptionSharePercent).dividedBy(HUNDRED);
    Money baseCosts = heatingCosts.minus(consumptionCosts);
    return new HeatingCostSplit(
        propertyId,
        year,
        fuelCosts,
        heatingAncillaryCosts,
        heatingCosts,
        consumptionSharePercent,
        baseCostMethod,
        baseCosts,
        consumptionCosts);
  }

  private static void requireValidShare(BigDecimal percent) {
    Objects.requireNonNull(percent, "consumptionSharePercent");
    if (percent.compareTo(MIN_CONSUMPTION_SHARE) < 0
        || percent.compareTo(MAX_CONSUMPTION_SHARE) > 0) {
      throw new IllegalArgumentException("consumption share must be 50–70 %: " + percent);
    }
  }
}
