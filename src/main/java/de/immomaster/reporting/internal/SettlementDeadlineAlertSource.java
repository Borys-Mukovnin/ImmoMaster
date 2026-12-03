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
 * F-47, E-21, T-31 (figure 7): one alert per property and year whose settlement is not released
 * yet. INFO as in figure 7 ("Betriebskostenabrechnung 2025 – Frist nach § 556 Abs. 3 BGB endet am
 * 31.12.2026. Status: OFFEN."), WARNING "Abrechnungsfrist endet am …" from the warning period on
 * (T-31), CRITICAL once the deadline has passed without the release. The deadline logic is in
 * settlement ({@link SettlementDeadlineService}); this class only presents it.
 */
@Component
class SettlementDeadlineAlertSource implements AlertSource {

  static final String TYPE = "SETTLEMENT_DEADLINE";

  /** TODO(#98): link to the period's wizard/pre-check once that page exists. */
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
        .filter(deadline -> inScope(properties, propertyId, deadline.propertyId()))
        .map(deadline -> toAlert(deadline, prefix(properties, propertyId, deadline.propertyId())))
        .toList();
  }

  /**
   * Builds the alert.
   *
   * @param prefix put before the text, e.g. the property name and ": " in the view of all
   *     properties; empty if the dashboard shows one property
   */
  static Alert toAlert(SettlementDeadline deadline, String prefix) {
    String date = GERMAN_DATE.format(deadline.deadline());
    String status = statusLabel(deadline.status());
    AlertLevel level;
    String title;
    String message;
    if (deadline.expired()) {
      level = AlertLevel.CRITICAL;
      title = "Abrechnungsfrist abgelaufen am " + date;
      message =
          ("%sBetriebskostenabrechnung %d – Frist nach § 556 Abs. 3 BGB endete am %s;"
                  + " Nachforderungen sind grundsätzlich ausgeschlossen. Status: %s.")
              .formatted(prefix, deadline.year(), date, status);
    } else if (deadline.warning()) {
      level = AlertLevel.WARNING;
      title = "Abrechnungsfrist endet am " + date;
      message =
          "%sBetriebskostenabrechnung %d – Frist nach § 556 Abs. 3 BGB endet am %s. Status: %s."
              .formatted(prefix, deadline.year(), date, status);
    } else {
      level = AlertLevel.INFO;
      title = "Betriebskostenabrechnung " + deadline.year();
      message =
          "%sFrist nach § 556 Abs. 3 BGB endet am %s. Status: %s.".formatted(prefix, date, status);
    }
    return new Alert(
        level,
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

  /**
   * Whether a deadline belongs to the dashboard's scope: the chosen property, or every active one
   * when none is chosen ({@link AlertSource} contract); settlement lists inactive properties too.
   */
  static boolean inScope(PropertyService properties, Long scope, long propertyId) {
    return scope != null
        || properties.findById(propertyId).map(PropertySummary::active).orElse(false);
  }

  /**
   * The property name before the alert text in the view of all properties, where the banner doesn't
   * show which property it belongs to; empty in the view of one property (figure 7).
   */
  static String prefix(PropertyService properties, Long scope, long propertyId) {
    if (scope != null) {
      return "";
    }
    return properties
            .findById(propertyId)
            .map(PropertySummary::name)
            .orElse("Liegenschaft " + propertyId)
        + ": ";
  }
}
