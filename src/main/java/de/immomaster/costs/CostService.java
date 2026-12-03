package de.immomaster.costs;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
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
   * <p>Items flagged {@link CostItemSummary#heating() heating} are listed for display and the
   * pre-check only. The allocation amounts of the allocatable ones are already contained in {@link
   * HeatingCostSplit#heatingAncillaryCosts()}, so the engine must allocate them through {@link
   * #heatingCostSplit} and not item by item.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the items ordered by BetrKV number (custom cost types last), then name; empty if there
   *     are none
   */
  List<CostItemSummary> costItems(long propertyId, int year);

  /**
   * Returns the heating costs and their split into base and consumption costs (F-34, R-07).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the split, or empty if the property has neither fuel data nor heating cost items in
   *     that year
   */
  Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year);

  /**
   * Returns the CO2 costs and their split into landlord and tenant share (F-35, R-09).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the split; a split with 0 € for wood fuels such as wood pellets (E-07, so the letter
   *     can show it, also without a record); empty if no CO2 data was recorded and the fuel is not
   *     wood
   * @throws de.immomaster.common.error.BusinessException if the tier table (system parameter {@code
   *     costs.co2-tiers}) is invalid, emissions are recorded for a property without living area, or
   *     an amount above 0 € is recorded for a wood fuel
   */
  Optional<Co2CostSplit> co2CostSplit(long propertyId, int year);

  /**
   * Returns the recorded consumption values (F-36) of all lease units and vacant rental units: one
   * value per lease unit (or vacant rental unit) and allocation key for the settlement year.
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

  /**
   * Degree days of a period per R-04, using for each calendar year the table valid in that year, so
   * periods that cross a year boundary (R-01 allows non-calendar periods) are handled correctly.
   *
   * @param period a closed period
   * @return the degree days in per mille
   * @throws IllegalStateException if the period is open-ended or no table is valid for one of its
   *     years
   */
  default BigDecimal degreeDays(DateRange period) {
    BigDecimal total = BigDecimal.ZERO;
    for (DateRange yearPart : period.splitByYear()) {
      int year = yearPart.start().getYear();
      DegreeDayTable table =
          degreeDayTable(year)
              .orElseThrow(() -> new IllegalStateException("No degree-day table for " + year));
      total = total.add(table.degreeDays(yearPart));
    }
    return total;
  }
}
