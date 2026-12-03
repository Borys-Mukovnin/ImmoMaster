package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.Objects;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.envers.Audited;
import org.hibernate.type.SqlTypes;

/** CO2 costs (F-35) of a property and settlement year; at most one per property and year. */
@Entity
@Table(name = "co2_cost")
@Audited
public class Co2Cost extends CostsEntity {

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "year", nullable = false)
  private Integer year;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  @Column(name = "emissions_kg", nullable = false, precision = 14, scale = 3)
  private BigDecimal emissionsKg;

  protected Co2Cost() {}

  /**
   * Creates the CO2 costs.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param amount the CO2 costs, at least 0
   * @param emissionsKg the emissions in kg, at least 0
   */
  public Co2Cost(long propertyId, int year, Money amount, BigDecimal emissionsKg) {
    this.propertyId = propertyId;
    this.year = year;
    change(amount, emissionsKg);
  }

  /**
   * Replaces the values.
   *
   * @param amount the CO2 costs, at least 0
   * @param emissionsKg the emissions in kg, at least 0
   */
  public void change(Money amount, BigDecimal emissionsKg) {
    Objects.requireNonNull(emissionsKg, "emissionsKg");
    if (emissionsKg.signum() < 0) {
      throw new IllegalArgumentException("emissionsKg must not be negative: " + emissionsKg);
    }
    this.amount = requireNonNegativeCents(amount, "amount");
    this.emissionsKg = emissionsKg;
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public int getYear() {
    return year;
  }

  public Money getAmount() {
    return amount;
  }

  public BigDecimal getEmissionsKg() {
    return emissionsKg;
  }
}
