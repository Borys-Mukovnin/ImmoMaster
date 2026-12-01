package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * CO2 costs of a property and year split into landlord and tenant share by the tier model (F-35,
 * R-09, E-07). The landlord share is shown separately in the letter. The tenant share is allocated
 * like the heating costs: with the same consumption share v and the same keys as {@link
 * HeatingCostSplit} (WVZ for the consumption part, AGT/NHN for the base part), but it is not added
 * to the heating costs H.
 *
 * <p>Create it with {@link #of}; the constructor only accepts values that match that calculation.
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param amount the CO2 costs; 0 € for fuels without CO2 price such as wood pellets (E-07)
 * @param emissionsKg the CO2 emissions in kg
 * @param specificEmissions kg CO2 per m² living area and year, which selects the tier
 * @param landlordSharePercent the landlord's share in percent from the tier table
 * @param landlordShare the landlord's part of the amount
 * @param tenantShare the tenants' part: amount − landlord share
 */
public record Co2CostSplit(
    long propertyId,
    int year,
    Money amount,
    BigDecimal emissionsKg,
    BigDecimal specificEmissions,
    BigDecimal landlordSharePercent,
    Money landlordShare,
    Money tenantShare) {

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  /**
   * Validates the split.
   *
   * @throws IllegalArgumentException if values are negative, the percentage is above 100 or the
   *     shares do not add up to the amount
   */
  public Co2CostSplit {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(emissionsKg, "emissionsKg");
    Objects.requireNonNull(specificEmissions, "specificEmissions");
    Objects.requireNonNull(landlordSharePercent, "landlordSharePercent");
    Objects.requireNonNull(landlordShare, "landlordShare");
    Objects.requireNonNull(tenantShare, "tenantShare");
    if (amount.isNegative() || emissionsKg.signum() < 0 || specificEmissions.signum() < 0) {
      throw new IllegalArgumentException("CO2 amount and emissions must not be negative");
    }
    if (landlordSharePercent.signum() < 0 || landlordSharePercent.compareTo(HUNDRED) > 0) {
      throw new IllegalArgumentException("landlord share must be 0–100 %: " + landlordSharePercent);
    }
    if (!landlordShare.equals(amount.times(landlordSharePercent).dividedBy(HUNDRED))) {
      throw new IllegalArgumentException("landlordShare must equal amount × landlord percentage");
    }
    if (!landlordShare.plus(tenantShare).equals(amount)) {
      throw new IllegalArgumentException("landlord + tenant share must equal the amount");
    }
  }

  /**
   * Splits the amount by the landlord percentage, unrounded (R-12).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param amount the CO2 costs
   * @param emissionsKg the CO2 emissions in kg
   * @param specificEmissions kg CO2 per m² and year
   * @param landlordSharePercent the landlord's share in percent from the tier table
   * @return the split
   */
  public static Co2CostSplit of(
      long propertyId,
      int year,
      Money amount,
      BigDecimal emissionsKg,
      BigDecimal specificEmissions,
      BigDecimal landlordSharePercent) {
    Money landlordShare = amount.times(landlordSharePercent).dividedBy(HUNDRED);
    return new Co2CostSplit(
        propertyId,
        year,
        amount,
        emissionsKg,
        specificEmissions,
        landlordSharePercent,
        landlordShare,
        amount.minus(landlordShare));
  }
}
