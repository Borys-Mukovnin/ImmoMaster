package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * Heating costs of a property and year split into base and consumption costs (F-34, R-07, E-06).
 *
 * <p>Create it with {@link #of}; the constructor only accepts values that match that calculation.
 * The CO2 tenant share is <b>not</b> included here: it is reported separately in {@link
 * Co2CostSplit} and allocated with the same keys and share (R-09).
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param fuelCosts fuel costs per FIFO (F-33, R-08)
 * @param heatingAncillaryCosts Σ {@link CostItemSummary#allocationAmount()} of the year's
 *     allocatable cost items flagged "Heizkosten" (non-allocatable ones are borne by the landlord)
 * @param heatingCosts H = fuel costs + heating ancillary costs
 * @param heatingConsumptionShare v in percent, 50–70 (BR-07), from the property (E-06)
 * @param baseCostAllocationKey key for the base costs: {@link AllocationMethod#AGT} or {@link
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
    BigDecimal heatingConsumptionShare,
    AllocationMethod baseCostAllocationKey,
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
   *     NHN, or the amounts do not match the R-07 calculation
   */
  public HeatingCostSplit {
    Objects.requireNonNull(fuelCosts, "fuelCosts");
    Objects.requireNonNull(heatingAncillaryCosts, "heatingAncillaryCosts");
    Objects.requireNonNull(heatingCosts, "heatingCosts");
    Objects.requireNonNull(baseCosts, "baseCosts");
    Objects.requireNonNull(consumptionCosts, "consumptionCosts");
    requireValidShare(heatingConsumptionShare);
    if (baseCostAllocationKey != AllocationMethod.AGT
        && baseCostAllocationKey != AllocationMethod.NHN) {
      throw new IllegalArgumentException(
          "base-cost key must be AGT or NHN: " + baseCostAllocationKey);
    }
    if (!fuelCosts.plus(heatingAncillaryCosts).equals(heatingCosts)) {
      throw new IllegalArgumentException("heatingCosts must equal fuel + ancillary costs");
    }
    if (!consumptionCosts.equals(consumptionPart(heatingCosts, heatingConsumptionShare))) {
      throw new IllegalArgumentException("consumptionCosts must equal heatingCosts × v");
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
   * @param heatingAncillaryCosts Σ allocation amounts of the heating cost items
   * @param heatingConsumptionShare v in percent, 50–70
   * @param baseCostAllocationKey AGT or NHN
   * @return the split
   * @throws IllegalArgumentException if v is outside 50–70 % or the key is neither AGT nor NHN
   */
  public static HeatingCostSplit of(
      long propertyId,
      int year,
      Money fuelCosts,
      Money heatingAncillaryCosts,
      BigDecimal heatingConsumptionShare,
      AllocationMethod baseCostAllocationKey) {
    requireValidShare(heatingConsumptionShare);
    Money heatingCosts = fuelCosts.plus(heatingAncillaryCosts);
    Money consumptionCosts = consumptionPart(heatingCosts, heatingConsumptionShare);
    return new HeatingCostSplit(
        propertyId,
        year,
        fuelCosts,
        heatingAncillaryCosts,
        heatingCosts,
        heatingConsumptionShare,
        baseCostAllocationKey,
        heatingCosts.minus(consumptionCosts),
        consumptionCosts);
  }

  private static Money consumptionPart(Money heatingCosts, BigDecimal percent) {
    return heatingCosts.times(percent).dividedBy(HUNDRED);
  }

  private static void requireValidShare(BigDecimal percent) {
    Objects.requireNonNull(percent, "heatingConsumptionShare");
    if (percent.compareTo(MIN_CONSUMPTION_SHARE) < 0
        || percent.compareTo(MAX_CONSUMPTION_SHARE) > 0) {
      throw new IllegalArgumentException("consumption share must be 50–70 %: " + percent);
    }
  }
}
