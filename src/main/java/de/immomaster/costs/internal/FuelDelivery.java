package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/** Fuel delivery (Brennstofflieferung, F-33) for a property. */
@Entity
@Table(name = "fuel_delivery")
@Audited
public class FuelDelivery extends CostsEntity {

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @Column(name = "delivery_date", nullable = false)
  private LocalDate deliveryDate;

  @Column(length = 200)
  private String supplier;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal quantity;

  @Column(nullable = false, length = 20)
  private String unit;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  protected FuelDelivery() {}

  /**
   * Creates a delivery.
   *
   * @param propertyId the property
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, greater than 0
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount, at least 0
   */
  public FuelDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount) {
    this.propertyId = propertyId;
    change(deliveryDate, supplier, quantity, unit, amount);
  }

  /**
   * Replaces the values of the delivery.
   *
   * @param deliveryDate the delivery date
   * @param supplier the supplier, may be null
   * @param quantity the delivered quantity, greater than 0
   * @param unit the unit, e.g. "kg" or "l"
   * @param amount the invoice amount, at least 0
   */
  public void change(
      LocalDate deliveryDate, String supplier, BigDecimal quantity, String unit, Money amount) {
    Objects.requireNonNull(quantity, "quantity");
    if (quantity.signum() <= 0) {
      throw new IllegalArgumentException("quantity must be > 0: " + quantity);
    }
    this.deliveryDate = Objects.requireNonNull(deliveryDate, "deliveryDate");
    this.supplier = supplier;
    this.quantity = quantity;
    this.unit = Objects.requireNonNull(unit, "unit");
    this.amount = requireNonNegativeCents(amount, "amount");
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public LocalDate getDeliveryDate() {
    return deliveryDate;
  }

  public String getSupplier() {
    return supplier;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  public String getUnit() {
    return unit;
  }

  public Money getAmount() {
    return amount;
  }
}
