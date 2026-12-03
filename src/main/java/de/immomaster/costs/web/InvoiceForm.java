package de.immomaster.costs.web;

import de.immomaster.common.Money;
import de.immomaster.costs.InvoiceData;
import de.immomaster.costs.InvoiceDetails;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import org.springframework.validation.BindingResult;

/**
 * Form-backing object for adding and editing an invoice (F-32). All fields are text, so wrong input
 * gets a German message instead of a conversion error; required fields and ranges are checked by
 * the service.
 */
public class InvoiceForm {

  private static final DateTimeFormatter GERMAN_DATE =
      DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);

  private String invoiceDate;
  private String invoiceNumber;
  private String serviceFrom;
  private String serviceTo;
  private String amount;
  private String settlementYear;
  private Long version;

  /**
   * Fills a form with an existing invoice.
   *
   * @param invoice the invoice
   * @return the form
   */
  static InvoiceForm of(InvoiceDetails invoice) {
    InvoiceForm form = new InvoiceForm();
    form.invoiceDate = invoice.invoiceDate().toString();
    form.invoiceNumber = invoice.invoiceNumber();
    form.serviceFrom = invoice.servicePeriod().start().toString();
    form.serviceTo = invoice.servicePeriod().end().toString();
    form.amount = GermanNumbers.moneyInput(invoice.amount());
    form.settlementYear = String.valueOf(invoice.settlementYear());
    form.version = invoice.version();
    return form;
  }

  /**
   * Returns the entered fields for the service, or null if a field cannot be read. In that case a
   * German field error is added to {@code binding} for each such field.
   *
   * @param binding the binding result of this form
   * @return the data, or null
   */
  InvoiceData toData(BindingResult binding) {
    LocalDate date = parseDate("invoiceDate", invoiceDate, binding);
    LocalDate from = parseDate("serviceFrom", serviceFrom, binding);
    LocalDate to = parseDate("serviceTo", serviceTo, binding);
    Money money = parseAmount(binding);
    Integer year = parseYear(binding);
    return binding.hasErrors() ? null : new InvoiceData(date, invoiceNumber, from, to, money, year);
  }

  private static LocalDate parseDate(String field, String text, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    String value = text.strip();
    try {
      return value.contains(".") ? LocalDate.parse(value, GERMAN_DATE) : LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      binding.rejectValue(field, "invalid", "Bitte ein gültiges Datum angeben, z. B. 31.12.2025.");
      return null;
    }
  }

  private Money parseAmount(BindingResult binding) {
    if (amount == null || amount.isBlank()) {
      return null;
    }
    BigDecimal value = GermanNumbers.parse(amount);
    if (value == null) {
      binding.rejectValue(
          "amount", "invalid", "Bitte einen Betrag ab 0 als Zahl angeben, z. B. 1.234,56.");
      return null;
    }
    return Money.of(value);
  }

  private Integer parseYear(BindingResult binding) {
    if (settlementYear == null || settlementYear.isBlank()) {
      return null;
    }
    try {
      return Integer.valueOf(settlementYear.strip());
    } catch (NumberFormatException e) {
      binding.rejectValue(
          "settlementYear", "invalid", "Bitte das Abrechnungsjahr als Jahreszahl angeben.");
      return null;
    }
  }

  public String getInvoiceDate() {
    return invoiceDate;
  }

  public void setInvoiceDate(String invoiceDate) {
    this.invoiceDate = invoiceDate;
  }

  public String getInvoiceNumber() {
    return invoiceNumber;
  }

  public void setInvoiceNumber(String invoiceNumber) {
    this.invoiceNumber = invoiceNumber;
  }

  public String getServiceFrom() {
    return serviceFrom;
  }

  public void setServiceFrom(String serviceFrom) {
    this.serviceFrom = serviceFrom;
  }

  public String getServiceTo() {
    return serviceTo;
  }

  public void setServiceTo(String serviceTo) {
    this.serviceTo = serviceTo;
  }

  public String getAmount() {
    return amount;
  }

  public void setAmount(String amount) {
    this.amount = amount;
  }

  public String getSettlementYear() {
    return settlementYear;
  }

  public void setSettlementYear(String settlementYear) {
    this.settlementYear = settlementYear;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }
}
