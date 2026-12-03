package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import java.util.List;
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
 * the dashboard shows the deadline as INFO and from 01.10.2026 on as a warning.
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
          assertThat(alert.message()).contains("Gradtagtabelle");
        });
  }

  @Test
  @DisplayName(
      "F-47, F-64: before the warning period an INFO banner as in figure 7 (28.02.2026), no"
          + " incomplete-data alert")
  void beforeWarning() {
    List<Alert> result = alerts.openAlerts(PROPERTY, LocalDate.of(2026, 2, 28));
    assertThat(result)
        .filteredOn(alert -> alert.type().equals("SETTLEMENT_DEADLINE"))
        .extracting(Alert::level, Alert::title, Alert::message)
        .containsExactly(
            tuple(
                AlertLevel.INFO,
                "Betriebskostenabrechnung 2025",
                "Frist nach § 556 Abs. 3 BGB endet am 31.12.2026. Status: NICHT ANGELEGT."));
    assertThat(result).noneMatch(alert -> alert.type().equals("INCOMPLETE_SETTLEMENT_DATA"));
  }
}
