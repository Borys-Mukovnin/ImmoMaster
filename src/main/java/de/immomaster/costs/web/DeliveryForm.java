package de.immomaster.costs.web;

import de.immomaster.costs.FuelDeliveryDetails;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/** Form of a fuel delivery; numbers as German text. */
public class DeliveryForm {
  private Long id;
  private Long version;

  @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
  private LocalDate date;

  private String supplier;
  private String quantity;
  private String unit = "kg";
  private String amount;

  static DeliveryForm of(FuelDeliveryDetails d) {
    DeliveryForm form = new DeliveryForm();
    form.id = d.id();
    form.version = d.version();
    form.date = d.deliveryDate();
    form.supplier = d.supplier();
    form.quantity = GermanNumbers.quantity(d.quantity());
    form.unit = d.unit();
    form.amount = GermanNumbers.moneyInput(d.amount());
    return form;
  }

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  public LocalDate getDate() {
    return date;
  }

  public void setDate(LocalDate date) {
    this.date = date;
  }

  public String getSupplier() {
    return supplier;
  }

  public void setSupplier(String supplier) {
    this.supplier = supplier;
  }

  public String getQuantity() {
    return quantity;
  }

  public void setQuantity(String quantity) {
    this.quantity = quantity;
  }

  public String getUnit() {
    return unit;
  }

  public void setUnit(String unit) {
    this.unit = unit;
  }

  public String getAmount() {
    return amount;
  }

  public void setAmount(String amount) {
    this.amount = amount;
  }
}
