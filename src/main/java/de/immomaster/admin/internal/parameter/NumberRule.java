package de.immomaster.admin.internal.parameter;

import de.immomaster.common.error.BusinessException;
import java.math.BigDecimal;

/**
 * A number in a range.
 *
 * @param decimals allowed decimal places; 0 for parameters read with {@code getInt}
 * @param min smallest allowed value
 * @param max largest allowed value
 * @param unit German unit, e.g. "Monate"
 */
record NumberRule(int decimals, BigDecimal min, BigDecimal max, String unit)
    implements ParameterRule {

  static NumberRule whole(int min, int max, String unit) {
    return new NumberRule(0, BigDecimal.valueOf(min), BigDecimal.valueOf(max), unit);
  }

  static NumberRule decimal(String min, String max, String unit) {
    return new NumberRule(2, new BigDecimal(min), new BigDecimal(max), unit);
  }

  @Override
  public ParameterType type() {
    return ParameterType.NUMBER;
  }

  @Override
  public String hint() {
    return (decimals == 0 ? "Ganze Zahl" : "Zahl mit höchstens " + decimals + " Nachkommastellen")
        + " von "
        + Numbers.german(min)
        + " bis "
        + Numbers.german(max)
        + " ("
        + unit
        + ")";
  }

  @Override
  public String normalize(String value) {
    BigDecimal number =
        Numbers.parse(value, decimals)
            .filter(n -> n.compareTo(min) >= 0 && n.compareTo(max) <= 0)
            .orElseThrow(() -> new BusinessException("Ungültiger Wert. Erlaubt: " + hint() + "."));
    return Numbers.stored(number);
  }

  @Override
  public String display(String value) {
    return Numbers.german(new BigDecimal(value)) + " " + unit;
  }
}
