package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.settlement.SettlementResultService;
import java.time.Duration;
import java.util.Map;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * F-81: the export of the verification report reaches the audit log. Not transactional on purpose:
 * the audit listener only receives events of a committed transaction. Cleans up after itself.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SettlementReportExportAuditTests {

  @Autowired SettlementResultService results;
  @Autowired JdbcTemplate jdbc;

  private long propertyId;
  private long periodId;

  @BeforeEach
  void setUp() {
    propertyId =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Prüfberichthaus', 'Teststraße', '1', '12345', 'Teststadt')"
                + " RETURNING id",
            Long.class);
    periodId =
        jdbc.queryForObject(
            "INSERT INTO settlement_period (property_id, year, period_start, period_end, status)"
                + " VALUES (?, 2025, '2025-01-01', '2025-12-31', 'CALCULATED') RETURNING id",
            Long.class,
            propertyId);
  }

  @AfterEach
  void tearDown() {
    jdbc.update(
        "DELETE FROM audit_log WHERE object_type = 'SettlementReport' AND object_id = ?",
        Long.toString(periodId));
    jdbc.update("DELETE FROM settlement_period WHERE id = ?", periodId);
    jdbc.update("DELETE FROM property WHERE id = ?", propertyId);
  }

  @Test
  @DisplayName("F-81: a report export is stored in the audit log with property and year")
  void exportReachesAuditLog() {
    results.recordReportExport(periodId, "unbekannt");

    await().atMost(Duration.ofSeconds(10)).until(() -> count() == 1);
    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT action, details->>'propertyId' AS property, details->>'year' AS year"
                + " FROM audit_log WHERE object_type = 'SettlementReport' AND object_id = ?",
            Long.toString(periodId));
    assertThat(row)
        .containsEntry("action", "EXPORT_CREATED")
        .containsEntry("property", Long.toString(propertyId))
        .containsEntry("year", "2025");
  }

  @Test
  @DisplayName("F-81: no audit entry for a period that does not exist")
  void unknownPeriod() {
    assertThatThrownBy(() -> results.recordReportExport(-1, "c"))
        .isInstanceOf(NoSuchElementException.class);
    assertThat(count(-1)).isZero();
  }

  private long count() {
    return count(periodId);
  }

  private long count(long objectId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM audit_log WHERE object_type = 'SettlementReport' AND object_id = ?",
        Long.class,
        Long.toString(objectId));
  }
}
