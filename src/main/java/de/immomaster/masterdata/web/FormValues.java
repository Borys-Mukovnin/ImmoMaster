package de.immomaster.masterdata.web;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Comparator;
import org.springframework.validation.BindingResult;

/**
 * Parsing of the text fields of the master data forms. Wrong input becomes a German field message
 * and stays in the form (BR-11), never a technical error.
 */
final class FormValues {

  private static final DateTimeFormatter GERMAN_INPUT =
      DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);

  /** Catches two-digit years: browsers send 06.10.85 as year 0085. */
  private static final int MIN_YEAR = 1900;

  private static final int MAX_YEAR = 2099;

  private FormValues() {}

  /**
   * A date as browsers send it (2025-10-06) or as people type it without a date picker
   * (06.10.2025).
   *
   * @param example shown in the message, e.g. "06.10.1985"
   * @return the date, {@code null} for an empty field or wrong input (then with a field error)
   */
  static LocalDate date(String field, String value, String example, BindingResult binding) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String text = value.strip();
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
        field, "invalid", "Bitte ein gültiges Datum angeben, z. B. " + example + ".");
    return null;
  }

  /**
   * A number with a decimal comma (65,5 or 1.234,5) or point (65.5). Without a comma, points that
   * group thousands (1.500 or 1.234.567) are read as such, as German users type them.
   *
   * @param example shown in the message, e.g. "65,50"
   * @return the number, {@code null} for an empty field or wrong input (then with a field error)
   */
  static BigDecimal decimal(String field, String value, String example, BindingResult binding) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String text = value.strip().replace(" ", "");
    if (text.contains(",") || text.matches("[+-]?\\d{1,3}(\\.\\d{3})+")) {
      text = text.replace(".", "").replace(',', '.');
    }
    if (text.matches("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)")) {
      return new BigDecimal(text);
    }
    binding.rejectValue(field, "invalid", "Bitte eine Zahl angeben, z. B. " + example + ".");
    return null;
  }

  /** A number for a form field: decimal comma, no trailing zeros, e.g. "62,5". */
  static String text(BigDecimal value) {
    return value == null ? null : value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /** A date for a date field (2025-10-06). */
  static String text(LocalDate value) {
    return value == null ? null : value.toString();
  }

  /**
   * Validates {@code data} and adds the violations as field errors. A field that could not be
   * parsed keeps only its parse message.
   */
  static <T> void validate(T data, Validator validator, BindingResult binding) {
    validator.validate(data).stream()
        .sorted(Comparator.comparing(ConstraintViolation::getMessage))
        .forEach(violation -> {
          String field = violation.getPropertyPath().toString();
          if (!binding.hasFieldErrors(field)) {
            binding.rejectValue(field, "invalid", violation.getMessage());
          }
        });
  }
}
