package de.immomaster.settlement.internal;

import de.immomaster.common.Money;
import de.immomaster.costs.Co2CostSplit;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/**
 * The CO2 split (R-09) a period was calculated with. Stored because the tiers, the living area and
 * the fuel type can change later, while the results and their letters must not (F-46).
 */
@Embeddable
public class StoredCo2Split {

  @Column(name = "co2_amount", precision = 14, scale = 2)
  private Money amount;

  @Column(name = "co2_emissions_kg", precision = 24, scale = 10)
  private BigDecimal emissionsKg;

  @Column(name = "co2_specific_emissions", precision = 24, scale = 10)
  private BigDecimal specificEmissions;

  @Column(name = "co2_landlord_share_percent", precision = 5, scale = 2)
  private BigDecimal landlordSharePercent;

  protected StoredCo2Split() {}

  /**
   * The split as stored. Fails instead of letting the database round a value, because the letters
   * would then show a different split than the results were calculated with.
   *
   * @throws IllegalArgumentException if a value has more decimals than its column
   */
  static StoredCo2Split of(Co2CostSplit split) {
    StoredCo2Split stored = new StoredCo2Split();
    stored.amount = split.amount();
    stored.emissionsKg = fitting(split.emissionsKg(), 10, "emissions");
    stored.specificEmissions = fitting(split.specificEmissions(), 10, "specific emissions");
    stored.landlordSharePercent = fitting(split.landlordSharePercent(), 2, "landlord share");
    fitting(split.amount().amount(), 2, "amount");
    return stored;
  }

  private static BigDecimal fitting(BigDecimal value, int scale, String name) {
    if (value.stripTrailingZeros().scale() > scale) {
      throw new IllegalArgumentException(
          "CO2 " + name + " " + value.toPlainString() + " has more than " + scale + " decimals");
    }
    return value;
  }

  Co2CostSplit toSplit(long propertyId, int year) {
    return Co2CostSplit.of(
        propertyId, year, amount, emissionsKg, specificEmissions, landlordSharePercent);
  }
}
