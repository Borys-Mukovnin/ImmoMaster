package de.immomaster.reporting.internal;

import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.internal.query.AlertQueries;
import de.immomaster.reporting.internal.query.AlertQueries.EndingLease;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * F-64: leases that end (fixed term or after termination, F-13) within the next days, by default
 * 90. Level INFO.
 */
@Component
@EnableConfigurationProperties(ReportingProperties.class)
class LeaseEndAlertSource implements AlertSource {

  static final String TYPE = "LEASE_END";
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final AlertQueries queries;
  private final int days;

  LeaseEndAlertSource(AlertQueries queries, ReportingProperties properties) {
    this.queries = queries;
    this.days = properties.leaseEndAlertDays();
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    return queries
        .leasesEndingBetween(propertyId, referenceDate, referenceDate.plusDays(days))
        .stream()
        .map(lease -> toAlert(lease, referenceDate))
        .toList();
  }

  static Alert toAlert(EndingLease lease, LocalDate referenceDate) {
    long daysLeft = ChronoUnit.DAYS.between(referenceDate, lease.endDate());
    String title;
    if (daysLeft == 0) {
      title = "Vertragsende heute";
    } else if (daysLeft == 1) {
      title = "Vertragsende morgen";
    } else {
      title = "Vertragsende in " + daysLeft + " Tagen";
    }
    String message =
        "Vertrag %s (%s) endet am %s."
            .formatted(lease.leaseNumber(), lease.unitCodes(), GERMAN_DATE.format(lease.endDate()));
    return new Alert(
        AlertLevel.INFO, TYPE, title, message, lease.propertyId(), "/leases/" + lease.leaseId());
  }
}
