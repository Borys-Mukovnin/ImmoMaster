package de.immomaster.admin.internal.parameter;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/** Number format of the stored parameters: plain digits with a dot, without exponent or sign. */
final class Numbers {

  // BigDecimal alone would also accept "1e5" or "+3"
  private static final Pattern PLAIN = Pattern.compile("[0-9]{1,9}(\\.[0-9]{1,9})?");

  private Numbers() {}

  /** Parses a non-negative number with at most the given decimal places. */
  static Optional<BigDecimal> parse(String text, int maxDecimals) {
    String clean = text == null ? "" : text.strip();
    if (!PLAIN.matcher(clean).matches()) {
      return Optional.empty();
    }
    return Optional.of(new BigDecimal(clean)).filter(n -> n.scale() <= maxDecimals);
  }

  /** "12", "0.5": without trailing zeros. */
  static String stored(BigDecimal number) {
    return number.stripTrailingZeros().toPlainString();
  }

  /** "12", "0,5". */
  static String german(BigDecimal number) {
    return stored(number).replace('.', ',');
  }
}
