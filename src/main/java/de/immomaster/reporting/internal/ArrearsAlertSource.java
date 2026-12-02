package de.immomaster.reporting.internal;

import de.immomaster.reporting.Alert;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.internal.ArrearsLevels.Evaluation;
import de.immomaster.reporting.internal.ArrearsServiceImpl.EvaluatedArrears;
import de.immomaster.reporting.internal.ArrearsServiceImpl.LedgerNotReadyException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * F-61, E-23: one alert per lease in arrears with level Warnung or kritisch (figure 7). Hinweis
 * entries only appear in the arrears list, so small amounts don't fill the banner area.
 */
@Component
class ArrearsAlertSource implements AlertSource {

  static final String TYPE = "ARREARS";
  private static final Logger log = LoggerFactory.getLogger(ArrearsAlertSource.class);
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final ArrearsServiceImpl arrears;

  ArrearsAlertSource(ArrearsServiceImpl arrears) {
    this.arrears = arrears;
  }

  @Override
  public List<Alert> alerts(Long propertyId, LocalDate referenceDate) {
    List<EvaluatedArrears> evaluated;
    try {
      evaluated = arrears.evaluate(propertyId, referenceDate);
    } catch (LedgerNotReadyException e) {
      // TODO #15: the ledger's arrears API is still a stub; without this the dashboard would fail.
      log.debug("Arrears alerts skipped: {}", e.getMessage());
      return List.of();
    }
    return evaluated.stream()
        .filter(a -> a.entry().level() != AlertLevel.INFO)
        .map(ArrearsAlertSource::toAlert)
        .toList();
  }

  static Alert toAlert(EvaluatedArrears arrears) {
    ArrearsEntry entry = arrears.entry();
    Evaluation evaluation = arrears.evaluation();
    String who =
        entry.unitCodes().isEmpty()
            ? entry.partyName()
            : "%s (%s)".formatted(entry.partyName(), entry.unitCodes());
    String title;
    String message;
    if (entry.level() == AlertLevel.CRITICAL) {
      title = "Mietrückstand kritisch: %s – %s".formatted(who, entry.amount().format());
      message =
          "Warmmiete %s offen (§ 543 Abs. 2 Nr. 3 BGB)."
              .formatted(germanMonths(evaluation.rentMonths()));
    } else {
      title = "Mietrückstand: %s – %s".formatted(who, entry.amount().format());
      message =
          "Offen für %s, ältester Fälligkeitstag %s (Warmmiete %s)."
              .formatted(
                  germanMonths(evaluation.months()),
                  GERMAN_DATE.format(entry.oldestOpenDueDate()),
                  evaluation.monthlyRent().format());
    }
    return new Alert(
        entry.level(),
        TYPE,
        title,
        message,
        entry.propertyId(),
        "/ledger/leases/" + entry.leaseId(),
        "Zum Mietkonto ›");
  }

  /**
   * German list of months, the year once per year: "Januar und Februar 2026", "Dezember 2025,
   * Januar 2026".
   */
  static String germanMonths(List<YearMonth> months) {
    Map<Integer, List<String>> byYear = new LinkedHashMap<>();
    for (YearMonth month : months) {
      byYear
          .computeIfAbsent(month.getYear(), y -> new ArrayList<>())
          .add(month.getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN));
    }
    List<String> parts = new ArrayList<>();
    byYear.forEach((year, names) -> parts.add(joinGerman(names) + " " + year));
    return String.join(", ", parts);
  }

  private static String joinGerman(List<String> names) {
    if (names.size() == 1) {
      return names.getFirst();
    }
    return String.join(", ", names.subList(0, names.size() - 1)) + " und " + names.getLast();
  }
}
