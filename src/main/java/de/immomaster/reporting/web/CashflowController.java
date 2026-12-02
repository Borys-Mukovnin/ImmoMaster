package de.immomaster.reporting.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.CashflowReport;
import de.immomaster.reporting.CashflowService;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Year;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Cashflow report (F-62): income and expenses per month for one property or all active properties,
 * the year's rent due vs paid, and the report as CSV. Readable by every role (management: "nur
 * lesen und Berichte", spec 1.4).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class CashflowController {

  static final int MIN_YEAR = 2000;
  static final int MAX_YEAR = 2100;
  static final String LEDGER_NOT_READY =
      "Die Einnahmen aus den Mietkonten sind noch nicht verfügbar. Der Cashflow-Bericht kann"
          + " deshalb noch nicht erstellt werden.";

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private final CashflowService cashflow;
  private final PropertyService properties;
  private final Clock clock;

  CashflowController(
      CashflowService cashflow, PropertyService properties, ObjectProvider<Clock> clock) {
    this.cashflow = cashflow;
    this.properties = properties;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/reporting/cashflow")
  String show(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) Integer year,
      Model model) {
    Year chosenYear = year(year);
    List<String> errors = new ArrayList<>();
    model.addAttribute("errors", errors);
    if (year != null && (year < MIN_YEAR || year > MAX_YEAR)) {
      errors.add(
          "Bitte ein Jahr zwischen "
              + MIN_YEAR
              + " und "
              + MAX_YEAR
              + " wählen. Angezeigt wird "
              + chosenYear
              + ".");
    }
    model.addAttribute("year", chosenYear.getValue());
    model.addAttribute("minYear", MIN_YEAR);
    model.addAttribute("maxYear", MAX_YEAR);

    Scope scope = scope(propertyId);
    List<PropertySummary> options = new ArrayList<>(properties.findActive());
    scope.property().filter(p -> !p.active()).ifPresent(options::add);
    model.addAttribute("properties", options);
    model.addAttribute("propertyId", scope.propertyId());
    model.addAttribute("scopeName", scope.name());
    if (scope.unknown()) {
      errors.add("Die gewählte Liegenschaft gibt es nicht. Angezeigt werden alle Liegenschaften.");
    }
    if (options.isEmpty() && properties.findAll().isEmpty()) {
      model.addAttribute("noProperties", true);
      return "reporting/cashflow";
    }

    Optional<CashflowReport> report = report(scope.propertyId(), chosenYear);
    if (report.isEmpty()) {
      model.addAttribute("info", LEDGER_NOT_READY);
      return "reporting/cashflow";
    }
    model.addAttribute("rows", CashflowView.months(report.get()));
    model.addAttribute("totals", CashflowView.totals(report.get()));
    model.addAttribute("rentDue", report.get().rentDue().format());
    model.addAttribute("rentPaid", report.get().rentPaid().format());
    model.addAttribute("rentOpen", report.get().rentOpen().format());
    model.addAttribute("unassigned", report.get().unassigned().format());
    model.addAttribute("unassignedLabel", CashflowView.UNASSIGNED_LABEL);
    return "reporting/cashflow";
  }

  @GetMapping("/reporting/cashflow/export")
  ResponseEntity<byte[]> export(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) Integer year) {
    Year chosenYear = year(year);
    Scope scope = scope(propertyId);
    Optional<CashflowReport> report = report(scope.propertyId(), chosenYear);
    if (report.isEmpty()) {
      URI page =
          UriComponentsBuilder.fromPath("/reporting/cashflow")
              .queryParamIfPresent("propertyId", Optional.ofNullable(scope.propertyId()))
              .queryParam("year", chosenYear.getValue())
              .build()
              .toUri();
      return ResponseEntity.status(HttpStatus.SEE_OTHER).location(page).build();
    }
    byte[] body = CashflowView.csv(report.get(), scope.name()).getBytes(StandardCharsets.UTF_8);
    byte[] withBom = new byte[UTF8_BOM.length + body.length];
    System.arraycopy(UTF8_BOM, 0, withBom, 0, UTF8_BOM.length);
    System.arraycopy(body, 0, withBom, UTF8_BOM.length, body.length);
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("cashflow-" + chosenYear + ".csv")
                .build()
                .toString())
        .body(withBom);
  }

  /** The report, or empty while the ledger's income API is still the stub. */
  private Optional<CashflowReport> report(Long propertyId, Year year) {
    try {
      return Optional.of(cashflow.report(propertyId, year));
    } catch (UnsupportedOperationException e) {
      // TODO #15: remove once the ledger stub is replaced; then this is a real error again.
      return Optional.empty();
    }
  }

  /** The requested year if within range, otherwise the current year. */
  private Year year(Integer year) {
    if (year != null && year >= MIN_YEAR && year <= MAX_YEAR) {
      return Year.of(year);
    }
    return Year.now(clock);
  }

  /** The chosen property; an unknown ID falls back to all properties. */
  private Scope scope(Long propertyId) {
    if (propertyId == null) {
      return new Scope(null, Optional.empty(), DashboardController.ALL_PROPERTIES, false);
    }
    Optional<PropertySummary> property = properties.findById(propertyId);
    return property
        .map(p -> new Scope(p.id(), property, p.name(), false))
        .orElseGet(
            () -> new Scope(null, Optional.empty(), DashboardController.ALL_PROPERTIES, true));
  }

  private record Scope(
      Long propertyId, Optional<PropertySummary> property, String name, boolean unknown) {}
}
