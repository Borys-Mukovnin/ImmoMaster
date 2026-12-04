package de.immomaster.costs.web;

import de.immomaster.common.Money;
import de.immomaster.costs.Co2CostDetails;
import de.immomaster.costs.ConsumptionReadingData;
import de.immomaster.costs.ConsumptionSlot;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelStockReadingDetails;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.validation.BindingResult;

/**
 * Form-backing objects of the heating page (F-33, F-35, F-36). All fields are text, so wrong input
 * gets a German message and stays in the field. Empty required fields are marked here; the services
 * check them again, and the ranges.
 */
final class HeatingForms {

  private static final String INVALID_QUANTITY =
      "Bitte eine Menge ab 0 als Zahl angeben, z. B. 1.234,5.";

  private HeatingForms() {}

  /** Reads a German number; blank gives null, anything else unreadable a field error and null. */
  private static BigDecimal number(
      String field, String text, String message, BindingResult binding) {
    if (text == null || text.isBlank()) {
      return null;
    }
    BigDecimal value = GermanNumbers.parse(text);
    if (value == null) {
      binding.rejectValue(field, "invalid", message);
    }
    return value;
  }

  private static Money amount(String field, String text, BindingResult binding) {
    BigDecimal value =
        number(field, text, "Bitte einen Betrag ab 0 als Zahl angeben, z. B. 1.234,56.", binding);
    return value == null ? null : Money.of(value);
  }

  /** Marks an empty required field, unless it is already marked as unreadable. */
  private static void require(String field, Object value, String message, BindingResult binding) {
    boolean empty = value == null || (value instanceof String text && text.isBlank());
    if (empty && !binding.hasFieldErrors(field)) {
      binding.rejectValue(field, "required", message);
    }
  }

  private static String text(BigDecimal value) {
    return value == null ? null : GermanNumbers.quantity(value);
  }

  private static String text(Money amount) {
    return amount == null ? null : GermanNumbers.moneyInput(amount);
  }

  /** A fuel delivery (F-33). */
  public static class DeliveryForm {

    private String deliveryDate;
    private String supplier;
    private String quantity;
    private String unit;
    private String amount;
    private Long version;

    static DeliveryForm of(FuelDeliveryDetails delivery) {
      DeliveryForm form = new DeliveryForm();
      form.deliveryDate = delivery.deliveryDate().toString();
      form.supplier = delivery.supplier();
      form.quantity = text(delivery.quantity());
      form.unit = delivery.unit();
      form.amount = text(delivery.amount());
      form.version = delivery.version();
      return form;
    }

    /** The entered values. */
    record Data(
        LocalDate deliveryDate, String supplier, BigDecimal quantity, String unit, Money amount) {}

    /** Returns the entered values, or null with field errors if one is missing or unreadable. */
    Data toData(BindingResult binding) {
      Data data =
          new Data(
              InvoiceForm.parseDate("deliveryDate", deliveryDate, binding),
              supplier,
              number("quantity", quantity, INVALID_QUANTITY, binding),
              unit,
              HeatingForms.amount("amount", amount, binding));
      require("deliveryDate", data.deliveryDate(), "Bitte das Lieferdatum angeben.", binding);
      require("quantity", data.quantity(), "Bitte die Liefermenge angeben.", binding);
      require("unit", data.unit(), "Bitte die Einheit angeben, z. B. kg.", binding);
      require("amount", data.amount(), "Bitte den Lieferbetrag angeben, notfalls 0.", binding);
      return binding.hasErrors() ? null : data;
    }

    public String getDeliveryDate() {
      return deliveryDate;
    }

    public void setDeliveryDate(String deliveryDate) {
      this.deliveryDate = deliveryDate;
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

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }

  /** A fuel stock reading (F-33). */
  public static class ReadingForm {

    private String readingDate;
    private String quantity;
    private String capacity;
    private String determinationMethod;
    private String value;
    private Long version;

    static ReadingForm of(FuelStockReadingDetails reading) {
      ReadingForm form = new ReadingForm();
      form.readingDate = reading.readingDate().toString();
      form.quantity = text(reading.quantity());
      form.capacity = text(reading.capacity());
      form.determinationMethod = reading.determinationMethod();
      form.value = reading.firstOpeningStock() ? text(reading.value()) : null;
      form.version = reading.version();
      return form;
    }

    /** The entered values. */
    record Data(
        LocalDate readingDate,
        BigDecimal quantity,
        BigDecimal capacity,
        String determinationMethod,
        Money value) {}

    /** Returns the entered values, or null with field errors if one is missing or unreadable. */
    Data toData(BindingResult binding) {
      Data data =
          new Data(
              InvoiceForm.parseDate("readingDate", readingDate, binding),
              number("quantity", quantity, INVALID_QUANTITY, binding),
              number("capacity", capacity, INVALID_QUANTITY, binding),
              determinationMethod,
              amount("value", value, binding));
      require("readingDate", data.readingDate(), "Bitte den Stichtag angeben.", binding);
      require("quantity", data.quantity(), "Bitte den Bestand angeben, notfalls 0.", binding);
      return binding.hasErrors() ? null : data;
    }

    public String getReadingDate() {
      return readingDate;
    }

    public void setReadingDate(String readingDate) {
      this.readingDate = readingDate;
    }

    public String getQuantity() {
      return quantity;
    }

    public void setQuantity(String quantity) {
      this.quantity = quantity;
    }

    public String getCapacity() {
      return capacity;
    }

    public void setCapacity(String capacity) {
      this.capacity = capacity;
    }

    public String getDeterminationMethod() {
      return determinationMethod;
    }

    public void setDeterminationMethod(String determinationMethod) {
      this.determinationMethod = determinationMethod;
    }

    public String getValue() {
      return value;
    }

    public void setValue(String value) {
      this.value = value;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }

  /** The CO2 costs of the year (F-35). */
  public static class Co2Form {

    private String amount;
    private String emissions;
    private Long version;

    static Co2Form of(Co2CostDetails co2) {
      Co2Form form = new Co2Form();
      form.amount = text(co2.amount());
      form.emissions = text(co2.emissionsKg());
      form.version = co2.version();
      return form;
    }

    /** The entered values. */
    record Data(Money amount, BigDecimal emissionsKg) {}

    /** Returns the entered values, or null if a field is empty or unreadable. */
    Data toData(BindingResult binding) {
      Data data =
          new Data(
              HeatingForms.amount("amount", amount, binding),
              number("emissions", emissions, INVALID_QUANTITY, binding));
      require("amount", data.amount(), "Bitte den Betrag angeben, notfalls 0.", binding);
      require("emissions", data.emissionsKg(), "Bitte den Ausstoß angeben, notfalls 0.", binding);
      return binding.hasErrors() ? null : data;
    }

    public String getAmount() {
      return amount;
    }

    public void setAmount(String amount) {
      this.amount = amount;
    }

    public String getEmissions() {
      return emissions;
    }

    public void setEmissions(String emissions) {
      this.emissions = emissions;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }

  /** The consumption values of the year, one row per user (F-36). */
  public static class ConsumptionForm {

    private List<ConsumptionRow> rows = new ArrayList<>();

    static ConsumptionForm of(List<ConsumptionSlot> slots) {
      ConsumptionForm form = new ConsumptionForm();
      slots.forEach(slot -> form.rows.add(ConsumptionRow.of(slot)));
      return form;
    }

    /**
     * Returns the rows the user changed, or null if a value can't be read (with field errors).
     * Unchanged rows are left out, so a value a colleague saved meanwhile isn't overwritten.
     */
    List<ConsumptionReadingData> changes(BindingResult binding) {
      List<ConsumptionReadingData> changes = new ArrayList<>();
      for (int i = 0; i < rows.size(); i++) {
        ConsumptionRow row = rows.get(i);
        if (!row.isChanged()) {
          continue;
        }
        BigDecimal value =
            number(
                "rows[" + i + "].value",
                row.value,
                "Bitte einen Verbrauchswert ab 0 als Zahl angeben, z. B. 1.234,5.",
                binding);
        changes.add(new ConsumptionReadingData(row.rentalUnitId, row.leaseUnitId, value));
      }
      return binding.hasErrors() ? null : changes;
    }

    /** Returns the values the page was loaded with, for the rows in {@link #changes} (F-85). */
    List<ConsumptionReadingData> seen() {
      return rows.stream()
          .filter(ConsumptionRow::isChanged)
          .map(row ->
              new ConsumptionReadingData(
                  row.rentalUnitId,
                  row.leaseUnitId,
                  row.original == null ? null : GermanNumbers.parse(row.original)))
          .toList();
    }

    public List<ConsumptionRow> getRows() {
      return rows;
    }

    public void setRows(List<ConsumptionRow> rows) {
      this.rows = rows;
    }
  }

  /** The value of one user; {@code original} is the value the page was loaded with. */
  public static class ConsumptionRow {

    private Long rentalUnitId;
    private Long leaseUnitId;
    private String value;
    private String original;

    static ConsumptionRow of(ConsumptionSlot slot) {
      ConsumptionRow row = new ConsumptionRow();
      row.rentalUnitId = slot.rentalUnitId();
      row.leaseUnitId = slot.leaseUnitId();
      row.value = text(slot.value());
      row.original = row.value;
      return row;
    }

    private boolean isChanged() {
      return rentalUnitId != null
          && !Objects.equals(value == null ? "" : value.strip(), original == null ? "" : original);
    }

    boolean isFor(ConsumptionSlot slot) {
      return Objects.equals(rentalUnitId, slot.rentalUnitId())
          && Objects.equals(leaseUnitId, slot.leaseUnitId());
    }

    public Long getRentalUnitId() {
      return rentalUnitId;
    }

    public void setRentalUnitId(Long rentalUnitId) {
      this.rentalUnitId = rentalUnitId;
    }

    public Long getLeaseUnitId() {
      return leaseUnitId;
    }

    public void setLeaseUnitId(Long leaseUnitId) {
      this.leaseUnitId = leaseUnitId;
    }

    public String getValue() {
      return value;
    }

    public void setValue(String value) {
      this.value = value;
    }

    public String getOriginal() {
      return original;
    }

    public void setOriginal(String original) {
      this.original = original;
    }
  }
}
