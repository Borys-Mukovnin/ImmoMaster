package de.immomaster.reporting.internal;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * F-64: settlement data that is still incomplete while the deadline approaches. One WARNING per
 * property and year whose settlement is open (or not created yet), whose deadline warning is active
 * (F-47) and whose pre-check (F-41) has errors. Links to the settlement, where the pre-check runs.
 */
@Component
class IncompleteSettlementDataAlertSource implements AlertSource {

  static final String TYPE = "INCOMPLETE_SETTLEMENT_DATA";

  private final SettlementDeadlineService deadlines;
  private final PrecheckService precheck;
  private final PropertyService properties;

  IncompleteSettlementDataAlertSource(
      SettlementDeadlineService deadlines, PrecheckService precheck, PropertyService properties) {
    this.deadlines = deadlines;
    this.precheck = precheck;
    this.properties = properties;
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    List<Alert> result = new ArrayList<>();
    for (SettlementDeadline deadline : deadlines.deadlines(propertyId, referenceDate)) {
      // a calculated period has passed the pre-check; a missing one counts as open
      if (!deadline.warning()
          || (deadline.status() != null && deadline.status() != SettlementStatus.OPEN)
          || !SettlementDeadlineAlertSource.inScope(
              properties, propertyId, deadline.propertyId())) {
        continue;
      }
      List<PrecheckItem> errors =
          precheck.precheck(deadline.propertyId(), deadline.year()).errors();
      if (!errors.isEmpty()) {
        result.add(
            toAlert(
                deadline,
                SettlementDeadlineAlertSource.prefix(properties, propertyId, deadline.propertyId()),
                errors));
      }
    }
    return result;
  }

  static Alert toAlert(SettlementDeadline deadline, String prefix, List<PrecheckItem> errors) {
    String message =
        "%sDie Vorprüfung der Betriebskostenabrechnung %d meldet %d Fehler, z. B. „%s“."
            .formatted(prefix, deadline.year(), errors.size(), errors.getFirst().message());
    return new Alert(
        AlertLevel.WARNING,
        TYPE,
        "Unvollständige Abrechnungsdaten " + deadline.year(),
        message,
        deadline.propertyId(),
        SettlementDeadlineAlertSource.LINK,
        "Zur Vorprüfung ›");
  }
}
