package de.immomaster.costs.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * The CO2 tier table (R-09, E-07) from the system parameter {@code costs.co2-tiers}: entries {@code
 * lowerBound:percent}, lower bound in kg CO2 per m² and year, percent = landlord share. A value
 * belongs to the tier with the highest lower bound not above it, so {@code 12:10} means "12 to
 * below the next bound → 10 %".
 */
final class Co2Tiers {

  /** System parameter key of the tier table. */
  static final String PARAMETER = "costs.co2-tiers";

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final String INVALID =
      "Der Systemparameter costs.co2-tiers (CO2-Stufenmodell) ist ungültig.";

  private record Tier(BigDecimal lowerBound, BigDecimal percent) {}

  private final List<Tier> tiers;

  private Co2Tiers(List<Tier> tiers) {
    this.tiers = tiers;
  }

  /**
   * Reads the table from the system parameters.
   *
   * @param parameters the system parameters
   * @return the table
   * @throws BusinessException if the parameter is missing or invalid
   */
  static Co2Tiers from(SystemParameters parameters) {
    List<String> entries;
    try {
      entries = parameters.getList(PARAMETER);
    } catch (IllegalStateException e) {
      throw new BusinessException(INVALID, e);
    }
    return parse(entries);
  }

  /**
   * Parses the table.
   *
   * @param entries the entries of the parameter, e.g. {@code ["0:0", "12:10", …]}
   * @return the table
   * @throws BusinessException if an entry is malformed, the first bound is not 0, the bounds do not
   *     ascend strictly or a percentage is outside 0–100
   */
  static Co2Tiers parse(List<String> entries) {
    List<Tier> tiers = new ArrayList<>();
    for (String entry : entries) {
      String[] parts = entry.split(":", -1);
      if (parts.length != 2) {
        throw new BusinessException(INVALID);
      }
      Tier tier;
      try {
        tier = new Tier(new BigDecimal(parts[0].trim()), new BigDecimal(parts[1].trim()));
      } catch (NumberFormatException e) {
        throw new BusinessException(INVALID, e);
      }
      if (tier.percent().signum() < 0 || tier.percent().compareTo(HUNDRED) > 0) {
        throw new BusinessException(INVALID);
      }
      if (tiers.isEmpty()
          ? tier.lowerBound().signum() != 0
          : tier.lowerBound().compareTo(tiers.getLast().lowerBound()) <= 0) {
        throw new BusinessException(INVALID);
      }
      tiers.add(tier);
    }
    if (tiers.isEmpty()) {
      throw new BusinessException(INVALID);
    }
    return new Co2Tiers(List.copyOf(tiers));
  }

  /**
   * Returns the landlord share for a specific emission value.
   *
   * @param specificEmissions kg CO2 per m² and year, ≥ 0
   * @return the landlord share in percent
   */
  BigDecimal landlordSharePercent(BigDecimal specificEmissions) {
    return tiers.get(tierNumber(specificEmissions) - 1).percent();
  }

  /**
   * Returns the tier of a specific emission value.
   *
   * @param specificEmissions kg CO2 per m² and year, ≥ 0
   * @return the position in the table, starting at 1
   */
  int tierNumber(BigDecimal specificEmissions) {
    int number = 1;
    for (int i = 1; i < tiers.size(); i++) {
      if (tiers.get(i).lowerBound().compareTo(specificEmissions) <= 0) {
        number = i + 1;
      }
    }
    return number;
  }
}
