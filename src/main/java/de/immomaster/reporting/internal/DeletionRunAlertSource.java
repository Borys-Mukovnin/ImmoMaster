package de.immomaster.reporting.internal;

import de.immomaster.common.security.Role;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.internal.query.AlertQueries;
import de.immomaster.reporting.internal.query.AlertQueries.ProposedDeletionRun;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * F-64, 3.7: one INFO alert per deletion run that waits for the administrator's confirmation. Only
 * administrators see it, because only they can confirm a run. A run belongs to no property, so the
 * alert shows in every dashboard view (decision {@code
 * docs/decisions/2026-12-02-reporting-alerts-without-property.md}).
 */
@Component
class DeletionRunAlertSource implements AlertSource {

  static final String TYPE = "DELETION_RUN";
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final AlertQueries queries;

  DeletionRunAlertSource(AlertQueries queries) {
    this.queries = queries;
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    if (!currentUserIsAdmin()) {
      return List.of();
    }
    return queries.proposedDeletionRuns(referenceDate).stream()
        .map(DeletionRunAlertSource::toAlert)
        .toList();
  }

  static Alert toAlert(ProposedDeletionRun run) {
    String records =
        run.affectedCount() == 1 ? "1 Datensatz" : run.affectedCount() + " Datensätzen";
    return new Alert(
        AlertLevel.INFO,
        TYPE,
        "Fällige Löschungen",
        "Löschvorschlag vom %s mit %s wartet auf Bestätigung."
            .formatted(GERMAN_DATE.format(run.detectedOn()), records),
        null,
        "/admin/deletions",
        "Zum Löschlauf ›");
  }

  private static boolean currentUserIsAdmin() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.isAuthenticated()
        && authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .anyMatch(Role.ADMIN.authority()::equals);
  }
}
