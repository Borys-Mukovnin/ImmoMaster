package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/** Invoice (Beleg, F-32) of a cost item. */
@Entity
@Table(name = "invoice")
@Audited
public class Invoice extends CostsEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "cost_item_id", nullable = false)
  private CostItem costItem;

  @Column(name = "invoice_date", nullable = false)
  private LocalDate invoiceDate;

  @Column(name = "invoice_number", length = 100)
  private String invoiceNumber;

  @Column(name = "service_from", nullable = false)
  private LocalDate serviceFrom;

  @Column(name = "service_to", nullable = false)
  private LocalDate serviceTo;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  @Column(name = "file_path", length = 500)
  private String filePath;

  protected Invoice() {}

  /**
   * Creates an invoice.
   *
   * @param costItem the cost item it belongs to
   * @param invoiceDate the invoice date
   * @param invoiceNumber number or reference, may be null
   * @param servicePeriod the service period, a closed range
   * @param amount the amount in euros (cents)
   */
  public Invoice(
      CostItem costItem,
      LocalDate invoiceDate,
      String invoiceNumber,
      DateRange servicePeriod,
      Money amount) {
    this.costItem = Objects.requireNonNull(costItem, "costItem");
    this.invoiceDate = Objects.requireNonNull(invoiceDate, "invoiceDate");
    this.invoiceNumber = invoiceNumber;
    setServicePeriod(servicePeriod);
    // The entity allows negative amounts for later correction bookings; InvoiceService enforces
    // amounts >= 0 (BR-09). Only whole cents are enforced here.
    this.amount = requireCents(amount, "amount");
  }

  /**
   * Changes all editable fields; a different cost item moves the invoice to it (E-09).
   *
   * @param costItem the cost item it belongs to
   * @param invoiceDate the invoice date
   * @param invoiceNumber number or reference, may be null
   * @param servicePeriod the service period, a closed range
   * @param amount the amount in euros (cents)
   */
  public void change(
      CostItem costItem,
      LocalDate invoiceDate,
      String invoiceNumber,
      DateRange servicePeriod,
      Money amount) {
    this.costItem = Objects.requireNonNull(costItem, "costItem");
    this.invoiceDate = Objects.requireNonNull(invoiceDate, "invoiceDate");
    this.invoiceNumber = invoiceNumber;
    setServicePeriod(servicePeriod);
    this.amount = requireCents(amount, "amount");
  }

  public CostItem getCostItem() {
    return costItem;
  }

  public LocalDate getInvoiceDate() {
    return invoiceDate;
  }

  public String getInvoiceNumber() {
    return invoiceNumber;
  }

  /**
   * Returns the service period (Leistungszeitraum).
   *
   * @return a closed range
   */
  public DateRange getServicePeriod() {
    return DateRange.of(serviceFrom, serviceTo);
  }

  /**
   * Sets the service period.
   *
   * @param servicePeriod a closed range
   * @throws IllegalArgumentException if the range has no end
   */
  public void setServicePeriod(DateRange servicePeriod) {
    Objects.requireNonNull(servicePeriod, "servicePeriod");
    if (servicePeriod.isOpen()) {
      throw new IllegalArgumentException("service period needs an end date");
    }
    this.serviceFrom = servicePeriod.start();
    this.serviceTo = servicePeriod.end();
  }

  public Money getAmount() {
    return amount;
  }

  public String getFilePath() {
    return filePath;
  }
}
