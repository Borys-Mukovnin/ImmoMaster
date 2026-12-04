package de.immomaster.costs.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyService;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Looks up the tier of the CO2 tier model (R-09), to show it next to the split (F-35). */
@Component
public class Co2TierQuery {

  private final SystemParameters parameters;
  private final PropertyService properties;

  Co2TierQuery(SystemParameters parameters, PropertyService properties) {
    this.parameters = parameters;
    this.properties = properties;
  }

  /**
   * Returns the tier of a specific emission value.
   *
   * @param propertyId the property
   * @param specificEmissions kg CO2 per m² and year, ≥ 0
   * @return the number of the tier, starting at 1; empty for wood fuels, which have no CO2 costs to
   *     split (E-07)
   * @throws BusinessException if the tier table is invalid
   */
  public Optional<Integer> tierNumber(long propertyId, BigDecimal specificEmissions) {
    boolean woodFuel =
        properties
            .heatingSettings(propertyId)
            .map(HeatingSettings::fuelType)
            .map(CostServiceImpl::isWoodFuel)
            .orElse(false);
    return woodFuel
        ? Optional.empty()
        : Optional.of(Co2Tiers.from(parameters).tierNumber(specificEmissions));
  }
}
