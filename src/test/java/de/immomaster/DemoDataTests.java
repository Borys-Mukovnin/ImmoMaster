package de.immomaster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementRunResult;
import de.immomaster.settlement.SettlementService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;

/**
 * The demo database {@code demo/demo-data.sql} (guide: {@code demo/README.md}) must load into an
 * empty database and stay usable: the reference settlement 2025 runs through. The test has its own
 * database, because the script commits and moves sequences.
 */
@SpringBootTest(
    properties = {
      "immomaster.common.iban-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
      "immomaster.demo-data-test=true"
    })
@Import(TestcontainersConfiguration.class)
class DemoDataTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired SettlementService settlements;
  @Autowired PrecheckService precheck;
  @Autowired SettlementCalculationService calculation;

  private long count(String sql) {
    return jdbc.queryForObject(sql, Long.class);
  }

  @Test
  @WithMockUser(roles = "ADMIN")
  @DisplayName(
      "Demo data: loads once, refuses a database that is not empty, and settlement 2025 runs")
  void loadsAndSettles() throws Exception {
    String script = Files.readString(Path.of("demo/demo-data.sql"));
    jdbc.execute((java.sql.Connection connection) -> {
      try (var statement = connection.createStatement()) {
        statement.execute(script);
      }
      return null;
    });

    assertThat(count("SELECT count(*) FROM property")).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM lease")).isEqualTo(15);
    assertThat(count("SELECT count(*) FROM payment WHERE lease_id IS NULL"))
        .as("one open payment for the clarification list")
        .isEqualTo(1);
    assertThat(count("SELECT count(*) FROM lease WHERE draft")).isEqualTo(1);

    // Reference year 2025: no precheck error, seven parties (T-10).
    long period = settlements.createPeriod(1, 2025);
    precheck.confirmWarnings(
        period, precheck.precheck(period).warnings().stream().map(w -> w.key()).toList());
    assertThat(precheck.precheck(period).errors()).isEmpty();
    SettlementRunResult result =
        calculation.calculate(period, settlements.findPeriod(period).orElseThrow().version());
    assertThat(result.partyCount()).isEqualTo(7);
    assertThat(result.problems()).isEmpty();

    assertThatThrownBy(() ->
            jdbc.execute((java.sql.Connection connection) -> {
              try (var statement = connection.createStatement()) {
                statement.execute(script);
              }
              return null;
            }))
        .hasMessageContaining("leere Datenbank");
  }
}
