package de.immomaster.admin.internal.parameter;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.parameter.SystemParameters;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/** F-84: the {@link SystemParameters} port reads admin's {@code system_parameter} table. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SystemParametersAdapterIntegrationTests {

  private static final String TEST_KEY = "admin.test-parameter";

  @Autowired SystemParameters parameters;
  @Autowired JdbcTemplate jdbc;

  @AfterEach
  void removeTestParameter() {
    jdbc.update("DELETE FROM system_parameter WHERE param_key = ?", TEST_KEY);
  }

  @Test
  @DisplayName("F-84: reads a seeded parameter, typed")
  void readsSeededParameter() {
    assertThat(parameters.find("reporting.arrears-notice-days")).contains("5");
    assertThat(parameters.getInt("reporting.arrears-warning-monthly-rents")).isEqualTo(1);
    assertThat(parameters.getList("ledger.allocation-order")).startsWith("PREPAYMENT_OPERATING");
  }

  @Test
  @DisplayName("F-84: an unknown key is empty")
  void unknownKeyIsEmpty() {
    assertThat(parameters.find("reporting.no-such-parameter")).isEmpty();
  }

  @Test
  @DisplayName("F-84: a changed value is read at once, without a restart")
  void changedValueTakesEffectAtOnce() {
    jdbc.update(
        "INSERT INTO system_parameter (param_key, param_value) VALUES (?, ?)", TEST_KEY, "7");
    assertThat(parameters.getInt(TEST_KEY)).isEqualTo(7);

    jdbc.update("UPDATE system_parameter SET param_value = ? WHERE param_key = ?", "8", TEST_KEY);

    assertThat(parameters.getInt(TEST_KEY)).isEqualTo(8);
  }
}
