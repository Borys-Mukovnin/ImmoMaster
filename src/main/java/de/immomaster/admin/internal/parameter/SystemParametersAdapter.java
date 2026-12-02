package de.immomaster.admin.internal.parameter;

import de.immomaster.common.parameter.SystemParameters;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Implements the {@link SystemParameters} port on admin's table {@code system_parameter} (F-84).
 *
 * <p>Every call reads the table, without a cache, so a value the administrator changes takes effect
 * at once, without a restart. The parameters are read rarely (alerts, allocation, settlement), so
 * the extra query does not matter.
 */
@Component
class SystemParametersAdapter implements SystemParameters {

  private final JdbcTemplate jdbc;

  SystemParametersAdapter(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Looks up the stored value of a parameter.
   *
   * @param key the parameter key, e.g. {@code "reporting.arrears-notice-days"}
   * @return the stored text, or empty if no parameter has this key
   */
  @Override
  public Optional<String> find(String key) {
    List<String> values =
        jdbc.queryForList(
            "SELECT param_value FROM system_parameter WHERE param_key = ?", String.class, key);
    return values.stream().findFirst();
  }
}
