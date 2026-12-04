package de.immomaster.settlement.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.web.server.ResponseStatusException;

/**
 * Model of the settlement wizard frame (UC-10, figure 6) for the step pages: period, property,
 * step, status and the § 556 deadline hint ({@code templates/settlement/wizard.html}).
 */
@Component
class WizardFrame {

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  static final Map<SettlementStatus, String> STATUS_LABELS =
      Map.of(
          SettlementStatus.OPEN, "Offen",
          SettlementStatus.CALCULATED, "Berechnet",
          SettlementStatus.RELEASED, "Freigegeben",
          SettlementStatus.CLOSED, "Abgeschlossen");

  private final SettlementService settlements;
  private final SettlementDeadlineService deadlines;
  private final PropertyService properties;
  private final Clock clock;

  WizardFrame(
      SettlementService settlements,
      SettlementDeadlineService deadlines,
      PropertyService properties,
      ObjectProvider<Clock> clock) {
    this.settlements = settlements;
    this.deadlines = deadlines;
    this.properties = properties;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  /**
   * Adds the frame of a step to the model.
   *
   * @return the period
   * @throws ResponseStatusException 404 if the period does not exist
   */
  SettlementPeriodSummary add(Model model, long periodId, int step) {
    SettlementPeriodSummary period =
        settlements
            .findPeriod(periodId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    model.addAttribute("period", period);
    model.addAttribute("step", step);
    model.addAttribute("statusLabel", STATUS_LABELS.get(period.status()));
    model.addAttribute("propertyName", propertyName(period.propertyId()));
    model.addAttribute(
        "deadline",
        deadlines.deadlines(period.propertyId(), today()).stream()
            .filter(d -> d.year() == period.year())
            .findFirst()
            .map(SettlementDeadline::deadline)
            .map(GERMAN_DATE::format)
            .orElse(null));
    return period;
  }

  /** The property's name, or "–" if it does not exist. */
  String propertyName(long propertyId) {
    return properties.findById(propertyId).map(PropertySummary::name).orElse("–");
  }

  LocalDate today() {
    return LocalDate.now(clock);
  }
}
