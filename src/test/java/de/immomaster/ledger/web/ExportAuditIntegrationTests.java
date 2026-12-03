package de.immomaster.ledger.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.audit.AuditEvent;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * F-81: an export event recorded through {@link ExportAudit} ends up in the audit log. The audit
 * log only stores events published inside a transaction; the export controllers have none. No test
 * transaction here, so the commit really happens.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ExportAuditIntegrationTests {

  @Autowired ExportAudit exportAudit;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("F-81: a ledger export recorded outside any transaction is stored in the audit log")
  void storedInAuditLog() {
    String marker = UUID.randomUUID().toString();

    exportAudit.record(
        AuditEvent.of("EXPORT_CREATED", "AccountStatement", 8521L, "c")
            .withDetails(Map.of("marker", marker)));

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() ->
            assertThat(
                    jdbc.queryForObject(
                        "SELECT count(*) FROM audit_log WHERE action = 'EXPORT_CREATED'"
                            + " AND object_type = 'AccountStatement' AND object_id = '8521'"
                            + " AND details->>'marker' = ?",
                        Long.class,
                        marker))
                .isEqualTo(1L));
  }
}
