package de.immomaster.lease.web;

import de.immomaster.common.Money;
import de.immomaster.lease.ConditionChangeData;
import de.immomaster.lease.ConditionChangeReason;
import de.immomaster.lease.ConditionPeriodDetails;
import de.immomaster.lease.RentComponentType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.validation.BindingResult;

/**
 * Form "Änderung ab Datum" (UC-05). Amounts are text in German notation ("385,00"); {@link #toData}
 * parses them, everything else is checked by the service. The form always holds all values,
 * prefilled from the period in force on the chosen day (decision
 * 2026-12-03-lease-condition-change-on-period-start).
 */
public class ConditionChangeForm {

  private long version;

  /** ISO date from the hidden field; text so a bad value gets a German message, not Spring's. */
  private String validFrom;

  private String reason;
  private String baseRent;
  private String prepaymentOperating;
  private String prepaymentHeating;
  private String prepaymentUtilities;
  private Map<Long, String> additionalRents = new LinkedHashMap<>();
  private String householdSize;

  /** The form prefilled with the values of a period, for a change from {@code validFrom}. */
  static ConditionChangeForm of(ConditionPeriodDetails period, long version, LocalDate validFrom) {
    ConditionChangeForm form = new ConditionChangeForm();
    form.version = version;
    form.validFrom = validFrom.toString();
    form.baseRent = Amounts.input(period.baseRent());
    form.prepaymentOperating =
        Amounts.input(period.prepayments().get(RentComponentType.PREPAYMENT_OPERATING));
    form.prepaymentHeating =
        Amounts.input(period.prepayments().get(RentComponentType.PREPAYMENT_HEATING));
    form.prepaymentUtilities =
        Amounts.input(period.prepayments().get(RentComponentType.PREPAYMENT_UTILITIES));
    period
        .additionalRents()
        .forEach((unit, amount) -> form.additionalRents.put(unit, Amounts.input(amount)));
    form.householdSize = String.valueOf(period.householdSize());
    return form;
  }

  /**
   * Parses the form. Unreadable values become field errors in {@code binding}; then the result is
   * {@code null}. Empty prepayments and additional rents are left out (the component is removed).
   */
  ConditionChangeData toData(BindingResult binding) {
    LocalDate day = date(validFrom);
    if (day == null) {
      binding.rejectValue("validFrom", "required", "Bitte das Datum „gültig ab“ angeben.");
    }
    ConditionChangeReason why = null;
    try {
      why = reason == null || reason.isBlank() ? null : ConditionChangeReason.valueOf(reason);
    } catch (IllegalArgumentException e) {
      // unknown value: same message as none
    }
    if (why == null) {
      binding.rejectValue("reason", "required", "Bitte den Grund der Änderung wählen.");
    }
    Money base = Amounts.parse(baseRent, "baseRent", binding);
    if (base == null && !binding.hasFieldErrors("baseRent")) {
      binding.rejectValue("baseRent", "required", "Bitte die Kaltmiete angeben.");
    }
    Map<RentComponentType, Money> prepayments = new EnumMap<>(RentComponentType.class);
    put(
        prepayments,
        RentComponentType.PREPAYMENT_OPERATING,
        prepaymentOperating,
        "prepaymentOperating",
        binding);
    put(
        prepayments,
        RentComponentType.PREPAYMENT_HEATING,
        prepaymentHeating,
        "prepaymentHeating",
        binding);
    put(
        prepayments,
        RentComponentType.PREPAYMENT_UTILITIES,
        prepaymentUtilities,
        "prepaymentUtilities",
        binding);
    Map<Long, Money> additional = new LinkedHashMap<>();
    additionalRents.forEach((unit, text) -> {
      Money amount = Amounts.parse(text, "additionalRents[" + unit + "]", binding);
      if (amount != null) {
        additional.put(unit, amount);
      }
    });
    Integer household = null;
    if (householdSize == null || householdSize.isBlank()) {
      binding.rejectValue("householdSize", "required", "Bitte die Anzahl der Personen angeben.");
    } else {
      try {
        household = Integer.valueOf(householdSize.strip());
      } catch (NumberFormatException e) {
        binding.rejectValue("householdSize", "number", "Bitte eine ganze Zahl eingeben.");
      }
    }
    if (binding.hasErrors()) {
      return null;
    }
    return new ConditionChangeData(day, why, base, additional, prepayments, household);
  }

  /** The chosen day, {@code null} if empty or not an ISO date. */
  LocalDate validFromDate() {
    return date(validFrom);
  }

  static LocalDate date(String text) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      return LocalDate.parse(text.strip());
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static void put(
      Map<RentComponentType, Money> target,
      RentComponentType type,
      String text,
      String field,
      BindingResult binding) {
    Money amount = Amounts.parse(text, field, binding);
    if (amount != null) {
      target.put(type, amount);
    }
  }

  /** Amounts in German notation, for the form and the pages. */
  static final class Amounts {

    private Amounts() {}

    /** "385,00", or empty for no amount. */
    static String input(Money amount) {
      return amount == null ? "" : amount.amount().setScale(2).toPlainString().replace('.', ',');
    }

    /** German notation only: "1.234,56", "1234,5", "385"; a dot is always a thousands separator. */
    private static final Pattern GERMAN_AMOUNT =
        Pattern.compile("-?(\\d{1,3}(\\.\\d{3})+|\\d+)(,\\d{1,2})?");

    /** Parses an amount; {@code null} if empty or unreadable (then a field error). */
    static Money parse(String text, String field, BindingResult binding) {
      if (text == null || text.isBlank()) {
        return null;
      }
      String plain = text.replace("€", "").replace(" ", "").replace("\u00a0", "").strip();
      if (!GERMAN_AMOUNT.matcher(plain).matches()) {
        binding.rejectValue(
            field,
            "amount",
            "Bitte einen Betrag wie 1.234,56 eingeben (höchstens zwei Nachkommastellen).");
        return null;
      }
      if (plain.startsWith("-")) {
        binding.rejectValue(field, "amount", "Der Betrag darf nicht negativ sein.");
        return null;
      }
      return Money.of(new BigDecimal(plain.replace(".", "").replace(',', '.')));
    }
  }

  public long getVersion() {
    return version;
  }

  public void setVersion(long version) {
    this.version = version;
  }

  public String getValidFrom() {
    return validFrom;
  }

  public void setValidFrom(String validFrom) {
    this.validFrom = validFrom;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }

  public String getBaseRent() {
    return baseRent;
  }

  public void setBaseRent(String baseRent) {
    this.baseRent = baseRent;
  }

  public String getPrepaymentOperating() {
    return prepaymentOperating;
  }

  public void setPrepaymentOperating(String prepaymentOperating) {
    this.prepaymentOperating = prepaymentOperating;
  }

  public String getPrepaymentHeating() {
    return prepaymentHeating;
  }

  public void setPrepaymentHeating(String prepaymentHeating) {
    this.prepaymentHeating = prepaymentHeating;
  }

  public String getPrepaymentUtilities() {
    return prepaymentUtilities;
  }

  public void setPrepaymentUtilities(String prepaymentUtilities) {
    this.prepaymentUtilities = prepaymentUtilities;
  }

  public Map<Long, String> getAdditionalRents() {
    return additionalRents;
  }

  public void setAdditionalRents(Map<Long, String> additionalRents) {
    this.additionalRents = additionalRents;
  }

  public String getHouseholdSize() {
    return householdSize;
  }

  public void setHouseholdSize(String householdSize) {
    this.householdSize = householdSize;
  }
}
