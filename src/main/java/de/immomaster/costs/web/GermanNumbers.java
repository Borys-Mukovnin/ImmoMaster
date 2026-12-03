package de.immomaster.costs.web;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * German number input for the cost item pages, e.g. "1.234,56". Amounts are shown with {@link
 * Money#format()}.
 */
final class GermanNumbers {

  /** Digits with optional thousands dots and an optional decimal comma, e.g. 1.234,56 or 0,5. */
  private static final Pattern GERMAN_NUMBER =
      Pattern.compile("\\d{1,3}(\\.\\d{3})*(,\\d+)?|\\d+(,\\d+)?");

  private GermanNumbers() {}

  /**
   * Formats an amount for an input field: rounded to cents, without currency sign.
   *
   * @param amount the amount
   * @return e.g. "1.234,56"
   */
  static String moneyInput(Money amount) {
    return format("#,##0.00", amount.rounded().amount());
  }

  /**
   * Formats a decimal with at least one decimal place, e.g. the allocation factor.
   *
   * @param value the value
   * @return e.g. "1,0" or "0,75"
   */
  static String decimal(BigDecimal value) {
    return format("#,##0.0#########", value);
  }

  /**
   * Formats a quantity with up to 3 decimal places, e.g. a fuel stock.
   *
   * @param value the value
   * @return e.g. "11.065" or "1.500,5"
   */
  static String quantity(BigDecimal value) {
    return format("#,##0.###", value);
  }

  /**
   * Formats a percentage without trailing zeros.
   *
   * @param value the value in percent
   * @return e.g. "70" or "62,5"
   */
  static String percent(BigDecimal value) {
    return format("#,##0.##", value);
  }

  /**
   * Parses a German number. Spaces, no-break spaces and a euro sign are ignored.
   *
   * @param text the input, e.g. "1.234,56 €"
   * @return the value, or null if the text is not a non-negative number
   */
  static BigDecimal parse(String text) {
    String cleaned = text.replace((char) 0xA0, ' ').replace("€", "").replace(" ", "");
    if (!GERMAN_NUMBER.matcher(cleaned).matches()) {
      return null;
    }
    return new BigDecimal(cleaned.replace(".", "").replace(',', '.'));
  }

  private static String format(String pattern, BigDecimal value) {
    return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(Locale.GERMANY))
        .format(value);
  }
}
