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
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-64 lease-end alerts against {@code reporting/lease-end-alerts.sql}. Each test runs in a
 * rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/lease-end-alerts.sql")
class LeaseEndAlertIntegrationTests {

  private static final long PROPERTY_A = 9501;
  private static final long PROPERTY_B = 9502;
  private static final long SOLD_PROPERTY = 9503;
  private static final LocalDate REFERENCE_DATE = LocalDate.of(2026, 1, 1);

  @Autowired AlertService alerts;

  /** Only this source: the fixture's leases also raise settlement deadline alerts. */
  private List<Alert> leaseEndAlerts(Long propertyId) {
    return alerts.openAlerts(propertyId, REFERENCE_DATE).stream()
        .filter(alert -> alert.type().equals("LEASE_END"))
        .toList();
  }

  @Test
  @DisplayName(
      "F-64: lease ending within 90 days (incl. today and day 90) raises an INFO alert; day 91,"
          + " ended, open-ended, draft and anonymized leases don't")
  void leaseEndWindow() {
    List<Alert> result = leaseEndAlerts(PROPERTY_A);

    assertThat(result)
        .extracting(Alert::level, Alert::type, Alert::title, Alert::message, Alert::link)
        .containsExactly(
            tuple(
                AlertLevel.INFO,
                "LEASE_END",
                "Vertragsende heute",
                "Vertrag V-A-TODAY (A5) endet am 01.01.2026.",
                "/leases/9605"),
            tuple(
                AlertLevel.INFO,
                "LEASE_END",
                "Vertragsende in 73 Tagen",
                "Vertrag V-A-EARLY (A7) endet am 15.03.2026.",
                "/leases/9609"),
            tuple(
                AlertLevel.INFO,
                "LEASE_END",
                "Vertragsende in 90 Tagen",
                "Vertrag V-A-90 (A1, SP1) endet am 01.04.2026.",
                "/leases/9601"));
    assertThat(result).extracting(Alert::propertyId).containsOnly(PROPERTY_A);
  }

  @Test
  @DisplayName("F-64: a terminated lease alerts with its end date; the property filter applies")
  void terminatedLeaseAndPropertyFilter() {
    List<Alert> result = leaseEndAlerts(PROPERTY_B);

    assertThat(result)
        .singleElement()
        .satisfies(alert -> {
          assertThat(alert.title()).isEqualTo("Vertragsende in 89 Tagen");
          assertThat(alert.message()).isEqualTo("Vertrag V-B-TERM (B1) endet am 31.03.2026.");
          assertThat(alert.propertyId()).isEqualTo(PROPERTY_B);
        });
  }

  @Test
  @DisplayName("F-64/F-01: 'all' covers every active property; a sold one only when chosen")
  void allPropertiesSkipsDeactivated() {
    List<String> all =
        leaseEndAlerts(null).stream()
            .filter(a -> a.propertyId() != null && a.propertyId() >= 9501 && a.propertyId() <= 9503)
            .map(Alert::link)
            .toList();

    assertThat(all)
        .containsExactlyInAnyOrder("/leases/9605", "/leases/9609", "/leases/9601", "/leases/9607");
    assertThat(leaseEndAlerts(SOLD_PROPERTY))
        .extracting(Alert::link)
        .containsExactly("/leases/9608");
  }
}
