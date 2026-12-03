package de.immomaster.costs.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;

/** Looks up the tier of the CO2 tier model (R-09), to show it next to the split (F-35). */
@Component
public class Co2TierQuery {

  private final SystemParameters parameters;

  Co2TierQuery(SystemParameters parameters) {
    this.parameters = parameters;
  }

  /**
   * Returns the tier of a specific emission value.
   *
   * @param specificEmissions kg CO2 per m² and year, ≥ 0
   * @return the number of the tier, starting at 1
   * @throws BusinessException if the tier table is invalid
   */
  public int tierNumber(BigDecimal specificEmissions) {
    return Co2Tiers.from(parameters).tierNumber(specificEmissions);
  }
}
