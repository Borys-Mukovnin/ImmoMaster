package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.HeatingCostSplit;
import java.util.List;
import java.util.Objects;

/**
 * Everything the engine needs for one settlement period of a property. The settlement service
 * collects it from the other modules' public APIs; the engine itself never loads data.
 *
 * @param propertyId the property
 * @param period the settlement period P, a closed range (default calendar year, R-01)
 * @param units the rental units of the property
 * @param leaseUnits the lease units that may intersect P
 * @param conditionPeriods the condition periods of those leases
 * @param costItems the cost items of the settlement year
 * @param heatingCostSplit the heating cost split, or null if the property has no heating costs
 * @param co2CostSplit the CO2 split, or null if no CO2 costs were recorded
 * @param consumptionReadings the WVZ values
 * @param degreeDayTables the degree-day tables valid in the years of P
 * @param prepayments the prepayments per lease
 */
public record SettlementInput(
    long propertyId,
    DateRange period,
    List<EngineUnit> units,
    List<EngineLeaseUnit> leaseUnits,
    List<EngineConditionPeriod> conditionPeriods,
    List<CostItemSummary> costItems,
    HeatingCostSplit heatingCostSplit,
    Co2CostSplit co2CostSplit,
    List<ConsumptionReadingSummary> consumptionReadings,
    List<DegreeDayTable> degreeDayTables,
    List<LeasePrepayments> prepayments) {

  /**
   * Validates the period and copies the lists.
   *
   * @throws IllegalArgumentException if the period is open-ended
   */
  public SettlementInput {
    Objects.requireNonNull(period, "period");
    if (period.isOpen()) {
      throw new IllegalArgumentException("settlement period needs an end date");
    }
    units = copy(units);
    leaseUnits = copy(leaseUnits);
    conditionPeriods = copy(conditionPeriods);
    costItems = copy(costItems);
    consumptionReadings = copy(consumptionReadings);
    degreeDayTables = copy(degreeDayTables);
    prepayments = copy(prepayments);
  }

  /**
   * Creates an input with occupancy data only; cost data and prepayments are empty.
   *
   * @param propertyId the property
   * @param period the settlement period
   * @param units the rental units
   * @param leaseUnits the lease units
   * @param conditionPeriods the condition periods
   * @return the input
   */
  public static SettlementInput occupancy(
      long propertyId,
      DateRange period,
      List<EngineUnit> units,
      List<EngineLeaseUnit> leaseUnits,
      List<EngineConditionPeriod> conditionPeriods) {
    return new SettlementInput(
        propertyId,
        period,
        units,
        leaseUnits,
        conditionPeriods,
        List.of(),
        null,
        null,
        List.of(),
        List.of(),
        List.of());
  }

  private static <T> List<T> copy(List<T> list) {
    return list == null ? List.of() : List.copyOf(list);
  }
}
