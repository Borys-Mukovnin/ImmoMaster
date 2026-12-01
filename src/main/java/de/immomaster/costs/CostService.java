package de.immomaster.costs;

import java.util.List;
import java.util.Optional;

/**
 * Read access to the cost data of a property and settlement year for other modules, mainly the
 * settlement engine (F-42). All amounts are unrounded (R-12); the engine rounds on output.
 */
public interface CostService {

  /**
   * Returns the cost items of a property and settlement year with their amounts (F-31, F-32),
   * including items with 0 € and items whose cost type is not allocatable.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the items ordered by BetrKV number, then name; empty if there are none
   */
  List<CostItemSummary> costItems(long propertyId, int year);

  /**
   * Returns the heating costs and their split into base and consumption costs (F-34, R-07).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the split, or empty if the property has no heating costs in that year
   */
  Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year);

  /**
   * Returns the CO2 costs and their split into landlord and tenant share (F-35, R-09).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the split, or empty if no CO2 costs were recorded
   */
  Optional<Co2CostSplit> co2CostSplit(long propertyId, int year);

  /**
   * Returns the recorded consumption values (F-36) of all lease units and vacant rental units.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the readings; empty if none were recorded
   */
  List<ConsumptionReadingSummary> consumptionReadings(long propertyId, int year);

  /**
   * Returns the degree-day table that applies to a year: the one with the latest validity year that
   * is not after the given year (F-37).
   *
   * @param year the settlement year
   * @return the table, or empty if no table is valid yet
   */
  Optional<DegreeDayTable> degreeDayTable(int year);
}
