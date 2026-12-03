package de.immomaster.reporting.internal;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * F-47, E-21, T-31 (figure 7): one alert per property and year whose settlement deadline (§ 556
 * Abs. 3 BGB) is near: WARNING from the warning period on, CRITICAL once the deadline has passed
 * without the release. The deadline logic is in settlement ({@link SettlementDeadlineService});
 * this class only presents it.
 */
@Component
class SettlementDeadlineAlertSource implements AlertSource {

  static final String TYPE = "SETTLEMENT_DEADLINE";
  static final String LINK = "/settlements";
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final SettlementDeadlineService deadlines;
  private final PropertyService properties;

  SettlementDeadlineAlertSource(SettlementDeadlineService deadlines, PropertyService properties) {
    this.deadlines = deadlines;
    this.properties = properties;
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    return deadlines.deadlines(propertyId, referenceDate).stream()
        .filter(SettlementDeadline::warning)
        .map(deadline -> toAlert(deadline, propertyName(properties, deadline.propertyId())))
        .toList();
  }

  static Alert toAlert(SettlementDeadline deadline, String propertyName) {
    String date = GERMAN_DATE.format(deadline.deadline());
    String title;
    String message;
    if (deadline.expired()) {
      title = "Abrechnungsfrist abgelaufen am " + date;
      message =
          ("%s: Betriebskostenabrechnung %d – Frist nach § 556 Abs. 3 BGB endete am %s;"
                  + " Nachforderungen sind ausgeschlossen. Status: %s.")
              .formatted(propertyName, deadline.year(), date, statusLabel(deadline.status()));
    } else {
      title = "Abrechnungsfrist endet am " + date;
      message =
          "%s: Betriebskostenabrechnung %d – Frist nach § 556 Abs. 3 BGB endet am %s. Status: %s."
              .formatted(propertyName, deadline.year(), date, statusLabel(deadline.status()));
    }
    return new Alert(
        deadline.expired() ? AlertLevel.CRITICAL : AlertLevel.WARNING,
        TYPE,
        title,
        message,
        deadline.propertyId(),
        LINK,
        deadline.status() == SettlementStatus.CALCULATED
            ? "Zur Abrechnung ›"
            : "Abrechnung starten ›");
  }

  /** German status as in figure 7 ("Status: OFFEN"). */
  static String statusLabel(SettlementStatus status) {
    if (status == null) {
      return "NICHT ANGELEGT";
    }
    return switch (status) {
      case OPEN -> "OFFEN";
      case CALCULATED -> "BERECHNET";
      case RELEASED -> "FREIGEGEBEN";
      case CLOSED -> "ABGESCHLOSSEN";
    };
  }

  /** The property name for the alert text; the banner itself doesn't show the property. */
  static String propertyName(PropertyService properties, long propertyId) {
    return properties
        .findById(propertyId)
        .map(PropertySummary::name)
        .orElse("Liegenschaft " + propertyId);
  }
}
