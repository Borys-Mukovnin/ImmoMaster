package de.immomaster.ledger.web;

import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.internal.PaymentInput;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.validation.BindingResult;

/**
 * Payment form (UC-07 steps 1 and 4). Date and amount are bound as text, so wrong input leads to a
 * German field message and stays in the field (BR-11, T-32).
 */
public class PaymentForm extends PaymentChoiceForm {

  private static final DateTimeFormatter GERMAN_INPUT =
      DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);

  /** 1234 or 1.234, with an optional decimal comma; more than 2 decimals fail in PaymentInput. */
  private static final Pattern GERMAN_AMOUNT =
      Pattern.compile("-?(\\d{1,3}(\\.\\d{3})+|\\d+)(,\\d+)?");

  private static final int MAX_INTEGER_DIGITS = 12;

  /** Catches two-digit years: browsers send 06.10.25 as year 0025. */
  private static final int MIN_YEAR = 1900;

  private static final int MAX_YEAR = 2099;

  private String paymentDate;
  private String amount;
  private String payerIban;
  private String remittanceInfo;
  private String designation;

  /**
   * Parses and validates the fields with the constraints of {@link PaymentInput}; problems are
   * added to {@code binding} as field errors.
   *
   * @return the input without a lease; only usable if {@code binding} has no errors
   */
  PaymentInput toInput(Validator validator, BindingResult binding) {
    PaymentInput input =
        new PaymentInput(
            parseDate(binding),
            parseAmount(binding),
            payerIban,
            remittanceInfo,
            null,
            parseDesignation(binding));
    List<ConstraintViolation<PaymentInput>> violations =
        validator.validate(input).stream()
            .sorted(Comparator.comparing(ConstraintViolation::getMessage))
            .toList();
    for (ConstraintViolation<PaymentInput> violation : violations) {
      String field = violation.getPropertyPath().toString();
      if (!binding.hasFieldErrors(field)) { // one message per field, parse errors first
        binding.rejectValue(field, "invalid", violation.getMessage());
      }
    }
    return input;
  }

  private LocalDate parseDate(BindingResult binding) {
    if (paymentDate == null || paymentDate.isBlank()) {
      return null;
    }
    String text = paymentDate.strip();
    try {
      LocalDate date =
          text.contains(".") ? LocalDate.parse(text, GERMAN_INPUT) : LocalDate.parse(text);
      if (date.getYear() >= MIN_YEAR && date.getYear() <= MAX_YEAR) {
        return date;
      }
    } catch (DateTimeParseException e) {
      // same message as for an implausible year
    }
    binding.rejectValue(
        "paymentDate", "invalid", "Bitte ein gültiges Datum angeben, z. B. 06.10.2025.");
    return null;
  }

  private BigDecimal parseAmount(BindingResult binding) {
    if (amount == null || amount.isBlank()) {
      return null;
    }
    String text =
        amount.replace((char) 0xA0, ' ') /* no-break space, when pasted */.replace("€", "").strip();
    if (!GERMAN_AMOUNT.matcher(text).matches()) {
      binding.rejectValue(
          "amount", "invalid", "Bitte einen Betrag als Zahl angeben, z. B. 1.234,56.");
      return null;
    }
    BigDecimal value = new BigDecimal(text.replace(".", "").replace(',', '.'));
    if (value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
      binding.rejectValue("amount", "invalid", "Der Betrag ist zu groß.");
      return null;
    }
    return value;
  }

  private ChargeType parseDesignation(BindingResult binding) {
    if (designation == null || designation.isBlank()) {
      return null;
    }
    try {
      return ChargeType.valueOf(designation);
    } catch (IllegalArgumentException e) {
      binding.rejectValue(
          "designation", "invalid", "Bitte eine Zahlungsbestimmung aus der Liste wählen.");
      return null;
    }
  }

  public String getPaymentDate() {
    return paymentDate;
  }

  public void setPaymentDate(String paymentDate) {
    this.paymentDate = paymentDate;
  }

  public String getAmount() {
    return amount;
  }

  public void setAmount(String amount) {
    this.amount = amount;
  }

  public String getPayerIban() {
    return payerIban;
  }

  public void setPayerIban(String payerIban) {
    this.payerIban = payerIban;
  }

  public String getRemittanceInfo() {
    return remittanceInfo;
  }

  public void setRemittanceInfo(String remittanceInfo) {
    this.remittanceInfo = remittanceInfo;
  }

  public String getDesignation() {
    return designation;
  }

  public void setDesignation(String designation) {
    this.designation = designation;
  }
}
