package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-31 end to end: the reference property has leases in 2025 and no released settlement period, so
 * the dashboard shows the deadline alert from 01.10.2026 on.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/reference-property-2025.sql")
@WithMockUser(roles = "MANAGEMENT")
class SettlementDeadlineAlertIntegrationTests {

  private static final long PROPERTY = 9001;

  @Autowired AlertService alerts;

  @Test
  @DisplayName(
      "T-31, F-47: period 2025 not released on 01.10.2026 → \"Abrechnungsfrist endet am 31.12.2026\"")
  void t31() {
    assertThat(alerts.openAlerts(PROPERTY, LocalDate.of(2026, 10, 1)))
        .filteredOn(alert -> alert.type().equals("SETTLEMENT_DEADLINE"))
        .singleElement()
        .satisfies(alert -> {
          assertThat(alert.title()).isEqualTo("Abrechnungsfrist endet am 31.12.2026");
          assertThat(alert.level()).isEqualTo(AlertLevel.WARNING);
          assertThat(alert.message()).contains("Betriebskostenabrechnung 2025", "Status:");
        });
  }

  @Test
  @DisplayName(
      "F-64: open settlement data with pre-check errors in the warning period raises an alert")
  void incompleteData() {
    // the reference property has no degree-day table for 2025, an error of the pre-check
    assertThat(alerts.openAlerts(PROPERTY, LocalDate.of(2026, 10, 1)))
        .filteredOn(alert -> alert.type().equals("INCOMPLETE_SETTLEMENT_DATA"))
        .singleElement()
        .satisfies(alert -> {
          assertThat(alert.title()).isEqualTo("Unvollständige Abrechnungsdaten 2025");
          assertThat(alert.linkText()).isEqualTo("Zur Vorprüfung ›");
        });
  }

  @Test
  @DisplayName("F-47: no deadline or incomplete-data alert before the warning period (01.09.2026)")
  void beforeWarning() {
    assertThat(alerts.openAlerts(PROPERTY, LocalDate.of(2026, 9, 1)))
        .noneMatch(alert ->
            alert.type().startsWith("SETTLEMENT_DEADLINE")
                || alert.type().equals("INCOMPLETE_SETTLEMENT_DATA"));
  }
}
