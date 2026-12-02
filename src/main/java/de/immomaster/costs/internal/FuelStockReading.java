package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * Fuel stock reading (Bestandsablesung, F-33) at a reference date. The value is filled by the FIFO
 * valuation (R-08) and carried over as the next year's opening stock.
 */
@Entity
@Table(name = "fuel_stock_reading")
@Audited
public class FuelStockReading extends CostsEntity {

  @Column(name = "property_id", nullable = false)
  private Long propertyId;

  @Column(name = "reading_date", nullable = false)
  private LocalDate readingDate;

  @Column(nullable = false, precision = 14, scale = 3)
  private BigDecimal quantity;

  @Column(name = "stock_value", precision = 14, scale = 2)
  private Money stockValue;

  @Column(precision = 14, scale = 3)
  private BigDecimal capacity;

  @Column(name = "determination_method", length = 30)
  private String determinationMethod;

  protected FuelStockReading() {}

  /**
   * Creates a reading.
   *
   * @param propertyId the property
   * @param readingDate the reference date
   * @param quantity the stock quantity, at least 0
   */
  public FuelStockReading(long propertyId, LocalDate readingDate, BigDecimal quantity) {
    this.propertyId = propertyId;
    this.readingDate = Objects.requireNonNull(readingDate, "readingDate");
    this.quantity = Objects.requireNonNull(quantity, "quantity");
  }

  public Long getPropertyId() {
    return propertyId;
  }

  public LocalDate getReadingDate() {
    return readingDate;
  }

  public BigDecimal getQuantity() {
    return quantity;
  }

  /**
   * Replaces the stock quantity (re-entered reading).
   *
   * @param quantity the stock quantity, at least 0
   * @throws IllegalArgumentException if the quantity is negative
   */
  public void setQuantity(BigDecimal quantity) {
    Objects.requireNonNull(quantity, "quantity");
    if (quantity.signum() < 0) {
      throw new IllegalArgumentException("stock quantity must not be negative: " + quantity);
    }
    this.quantity = quantity;
  }

  public Money getStockValue() {
    return stockValue;
  }

  /**
   * Sets the stock value, rounded to cents by the caller (R-12).
   *
   * @param stockValue the value, or null if not valued yet
   * @throws IllegalArgumentException if the value is negative or not in whole cents
   */
  public void setStockValue(Money stockValue) {
    this.stockValue = stockValue == null ? null : requireNonNegativeCents(stockValue, "stockValue");
  }

  public BigDecimal getCapacity() {
    return capacity;
  }

  public void setCapacity(BigDecimal capacity) {
    this.capacity = capacity;
  }

  public String getDeterminationMethod() {
    return determinationMethod;
  }

  public void setDeterminationMethod(String determinationMethod) {
    this.determinationMethod = determinationMethod;
  }
}
