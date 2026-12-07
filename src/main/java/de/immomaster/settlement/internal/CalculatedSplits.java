package de.immomaster.settlement.internal;

import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.CostService;
import de.immomaster.costs.HeatingCostSplit;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The heating (R-07) and CO2 (R-09) splits a period's results were calculated with, for the letters
 * and the result overview (F-45, F-46). The calculation stores both with the period; only periods
 * calculated before they were stored (#248, #258) read them live from costs, as before.
 */
@Component
class CalculatedSplits {

  private final CostService costs;

  CalculatedSplits(CostService costs) {
    this.costs = costs;
  }

  /** The heating split of the period's calculation; empty without heating costs. */
  Optional<HeatingCostSplit> heating(SettlementPeriod period) {
    return period.isHeatingSplitRecorded()
        ? period.getHeatingSplit()
        : costs.heatingCostSplit(period.getPropertyId(), period.getYear());
  }

  /** The CO2 split of the period's calculation; empty without CO2 costs. */
  Optional<Co2CostSplit> co2(SettlementPeriod period) {
    return period.isCo2SplitRecorded()
        ? period.getCo2Split()
        : costs.co2CostSplit(period.getPropertyId(), period.getYear());
  }
}
