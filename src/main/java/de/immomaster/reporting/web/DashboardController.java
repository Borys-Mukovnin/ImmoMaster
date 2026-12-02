package de.immomaster.reporting.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.AlertService;
import de.immomaster.reporting.DashboardFigures;
import de.immomaster.reporting.DashboardService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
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

  private final DashboardService dashboard;
  private final AlertService alerts;
  private final PropertyService properties;
  private final Clock clock;

  DashboardController(
      DashboardService dashboard,
      AlertService alerts,
      PropertyService properties,
      ObjectProvider<Clock> clock) {
    this.dashboard = dashboard;
    this.alerts = alerts;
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
