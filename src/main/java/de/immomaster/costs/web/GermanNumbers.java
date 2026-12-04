package de.immomaster.costs.web;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * German number input and output for the costs pages, e.g. "1.234,56". Amounts are shown with
 * {@link Money#format()}.
 */
final class GermanNumbers {

  /**
   * Digits with optional thousands dots and an optional decimal comma, e.g. 1.234,56 or 0,5. A
   * group doesn't start with 0, so "0.500" is rejected instead of being read as 500.
   */
  private static final Pattern GERMAN_NUMBER =
      Pattern.compile("[1-9]\\d{0,2}(\\.\\d{3})+(,\\d+)?|\\d+(,\\d+)?");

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
   * Formats a quantity without needless decimal places.
   *
   * @param value the value
   * @return e.g. "9.441" or "812,5"
   */
  static String quantity(BigDecimal value) {
    return format("#,##0.##########", value);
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
