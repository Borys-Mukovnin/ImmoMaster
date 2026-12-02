package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * F-61: while the ledger's arrears API is still a stub (#15), the dashboard alerts must work. This
 * test is deliberately <em>not</em> {@code @Transactional}: only a real commit shows whether the
 * stub's exception marked the alert service's transaction rollback-only. Delete it with the stub.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ArrearsAlertsWithLedgerStubIntegrationTests {

  private static final long PROPERTY_ID = 9851;

  @Autowired AlertService alerts;
  @Autowired ArrearsService arrears;
  @Autowired JdbcTemplate jdbc;

  @BeforeEach
  void activeProperty() {
    jdbc.update(
        "INSERT INTO property (id, name, street, house_number, postal_code, city, active)"
            + " OVERRIDING SYSTEM VALUE VALUES (?, 'Stubhaus', 'Teststraße', '30', '42651',"
            + " 'Solingen', TRUE)",
        PROPERTY_ID);
  }

  @AfterEach
  void removeProperty() {
    jdbc.update("DELETE FROM property WHERE id = ?", PROPERTY_ID);
  }

  @Test
  @DisplayName(
      "F-61: the ledger stub does not break the dashboard alerts (no rollback-only commit)")
  void alertsWorkWithLedgerStub() {
    assertThat(alerts.openAlerts(null, LocalDate.of(2026, 1, 1)))
        .noneMatch(alert -> alert.type().equals("ARREARS"));
  }

  @Test
  @DisplayName("F-61: the arrears list itself reports that the ledger is not ready yet")
  void arrearsListFailsWithLedgerStub() {
    assertThatThrownBy(() -> arrears.arrears(PROPERTY_ID, LocalDate.of(2026, 1, 1)))
        .isInstanceOf(ArrearsUnavailableException.class)
        .hasMessageContaining("#15");
  }
}
