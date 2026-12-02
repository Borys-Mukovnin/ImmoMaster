package de.immomaster.reporting.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.AlertService;
import de.immomaster.reporting.ArrearsService;
import de.immomaster.reporting.ArrearsUnavailableException;
import de.immomaster.reporting.CashflowMonth;
import de.immomaster.reporting.CashflowService;
import de.immomaster.reporting.DashboardFigures;
import de.immomaster.reporting.DashboardService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Dashboard of figure 7 (F-60): alerts and key figures for one property or all properties at a
 * reference date, plus the key figures as CSV. Readable by every role (modules.md role table).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class DashboardController {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
  static final String ALL_PROPERTIES = "Alle Liegenschaften";
  static final int RENT_CHART_MONTHS = 6;
  static final String RENT_CHART_NOT_READY =
      "Die Zahlen aus den Mietkonten sind noch nicht verfügbar.";

  private final DashboardService dashboard;
  private final AlertService alerts;
  private final CashflowService cashflow;
  private final ArrearsService arrears;
  private final PropertyService properties;
  private final Clock clock;

  DashboardController(
      DashboardService dashboard,
      AlertService alerts,
      CashflowService cashflow,
      ArrearsService arrears,
      PropertyService properties,
      ObjectProvider<Clock> clock) {
    this.dashboard = dashboard;
    this.alerts = alerts;
    this.cashflow = cashflow;
    this.arrears = arrears;
    this.properties = properties;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/dashboard")
  String show(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      Model model) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", DashboardView.GERMAN_DATE.format(date));

    Scope scope = scope(propertyId);
    List<PropertySummary> options = new ArrayList<>(properties.findActive());
    scope.property().filter(p -> !p.active()).ifPresent(options::add);
    model.addAttribute("properties", options);
    model.addAttribute("propertyId", scope.propertyId());
    model.addAttribute("scopeName", scope.name());
    if (scope.unknown()) {
      model.addAttribute(
          "error",
          "Die gewählte Liegenschaft gibt es nicht. Angezeigt werden alle Liegenschaften.");
    }
    if (options.isEmpty()) {
      if (properties.findAll().isEmpty()) {
        model.addAttribute("noProperties", true);
        return "reporting/dashboard";
      }
      model.addAttribute("info", "Alle Liegenschaften sind deaktiviert.");
    }

    DashboardFigures figures = dashboard.keyFigures(scope.propertyId(), date);
    model.addAttribute("tiles", DashboardView.tiles(figures));
    model.addAttribute(
        "banners", DashboardView.banners(alerts.openAlerts(scope.propertyId(), date)));
    addRentChart(scope.propertyId(), date, model);
    try {
      model.addAttribute(
          "arrearsRows", ArrearsView.card(arrears.arrears(scope.propertyId(), date)));
    } catch (ArrearsUnavailableException e) {
      // TODO #15: the ledger cannot provide arrears yet; the card says so instead of failing.
      model.addAttribute("arrearsInfo", ArrearsController.LEDGER_NOT_READY);
    }
    return "reporting/dashboard";
  }

  @GetMapping("/dashboard/export")
  ResponseEntity<byte[]> export(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    Scope scope = scope(propertyId);
    String csv =
        DashboardView.csv(dashboard.keyFigures(scope.propertyId(), date), scope.name(), date);
    byte[] body = csv.getBytes(StandardCharsets.UTF_8);
    byte[] withBom = new byte[UTF8_BOM.length + body.length];
    System.arraycopy(UTF8_BOM, 0, withBom, 0, UTF8_BOM.length);
    System.arraycopy(body, 0, withBom, UTF8_BOM.length, body.length);
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("dashboard-" + date + ".csv")
                .build()
                .toString())
        .body(withBom);
  }

  /**
   * The card "Warmmiete je Monat – Soll und Ist" (figure 7): the last 6 months up to the reference
   * date, from the cashflow report of one or two calendar years.
   *
   * <p>Limitation: "paid" is what is allocated so far, not as of the reference date, because the
   * ledger's income API has no reference date yet. For a past reference date the bars may include
   * later payments (decision 2026-12-01 rule 4; see the PR of #56).
   */
  private void addRentChart(Long propertyId, LocalDate date, Model model) {
    model.addAttribute("rentChartMonths", RENT_CHART_MONTHS);
    YearMonth last = YearMonth.from(date);
    YearMonth first = last.minusMonths(RENT_CHART_MONTHS - 1);
    List<CashflowMonth> months = new ArrayList<>();
    try {
      for (int year = first.getYear(); year <= last.getYear(); year++) {
        cashflow.report(propertyId, Year.of(year)).months().stream()
            .filter(m -> !m.month().isBefore(first) && !m.month().isAfter(last))
            .forEach(months::add);
      }
    } catch (UnsupportedOperationException e) {
      // TODO #15: the ledger cannot provide income yet; the card says so instead of failing.
      model.addAttribute("rentChartInfo", RENT_CHART_NOT_READY);
      return;
    }
    model.addAttribute("rentChart", RentChart.of(months));
  }

  /** The chosen property; an unknown ID falls back to all properties. */
  private Scope scope(Long propertyId) {
    if (propertyId == null) {
      return new Scope(null, Optional.empty(), ALL_PROPERTIES, false);
    }
    Optional<PropertySummary> property = properties.findById(propertyId);
    return property
        .map(p -> new Scope(p.id(), property, p.name(), false))
        .orElseGet(() -> new Scope(null, Optional.empty(), ALL_PROPERTIES, true));
  }

  private record Scope(
      Long propertyId, Optional<PropertySummary> property, String name, boolean unknown) {}
}
