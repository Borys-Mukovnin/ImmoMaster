package de.immomaster.common.parameter;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Port: typed read access to the system parameters maintained by the administrator (F-84), e.g.
 * {@code ledger.allocation-order} or {@code costs.co2-tiers}. Implemented by admin (table {@code
 * system_parameter}); used by ledger, costs, reporting and settlement.
 *
 * <p>Keys are {@code <module>.<name>}, owned by the module that uses them. Implementations only
 * provide {@link #find(String)}; the typed getters parse the stored text. Tests can use {@link
 * #of(Map)}.
 */
public interface SystemParameters {

  /**
   * Looks up the raw value of a parameter.
   *
   * @param key the parameter key, e.g. {@code "settlement.deadline-months"}
   * @return the stored text, or empty if the parameter does not exist
   */
  Optional<String> find(String key);

  /**
   * Returns the raw value of a required parameter.
   *
   * @param key the parameter key
   * @return the stored text, trimmed
   * @throws IllegalStateException if the parameter does not exist
   */
  default String getString(String key) {
    return find(key)
        .map(String::trim)
        .orElseThrow(() -> new IllegalStateException("System parameter missing: " + key));
  }

  /**
   * Returns a required whole-number parameter.
   *
   * @param key the parameter key
   * @return the value
   * @throws IllegalStateException if the parameter is missing or not a whole number
   */
  default int getInt(String key) {
    String value = getString(key);
    try {
      return Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new IllegalStateException("System parameter " + key + " is not a number: " + value, e);
    }
  }

  /**
   * Returns a required decimal parameter (dot as decimal separator).
   *
   * @param key the parameter key
   * @return the value
   * @throws IllegalStateException if the parameter is missing or not a decimal number
   */
  default BigDecimal getDecimal(String key) {
    String value = getString(key);
    try {
      return new BigDecimal(value);
    } catch (NumberFormatException e) {
      throw new IllegalStateException("System parameter " + key + " is not a decimal: " + value, e);
    }
  }

  /**
   * Returns a required comma-separated list parameter, e.g. the allocation order (E-03).
   *
   * @param key the parameter key
   * @return the trimmed, non-empty entries in stored order
   * @throws IllegalStateException if the parameter is missing
   */
  default List<String> getList(String key) {
    return Arrays.stream(getString(key).split(","))
        .map(String::trim)
        .filter(entry -> !entry.isEmpty())
        .toList();
  }

  /**
   * Returns fixed parameters, for tests of the using modules.
   *
   * @param values the parameters by key
   * @return parameters backed by a copy of the map
   */
  static SystemParameters of(Map<String, String> values) {
    Map<String, String> copy = Map.copyOf(values);
    return key -> Optional.ofNullable(copy.get(key));
  }
}
