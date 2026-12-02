package de.immomaster.reporting.web;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.ArrearsService;
import de.immomaster.reporting.ArrearsUnavailableException;
import de.immomaster.reporting.web.ArrearsView.Sort;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.format.annotation.DateTimeFormat;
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
 * Arrears list per property and party (F-61) with filters, sorting, 25 rows per page and CSV export
 * (spec 3.5). Readable by every role (modules.md role table).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class ArrearsController {

  static final String LEDGER_NOT_READY =
      "Rückstände können angezeigt werden, sobald das Mietkonto fertig ist.";
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private final ArrearsService arrears;
  private final PropertyService properties;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  ArrearsController(
      ArrearsService arrears,
      PropertyService properties,
      ApplicationEventPublisher events,
      ObjectProvider<Clock> clock) {
    this.arrears = arrears;
    this.properties = properties;
    this.events = events;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/reporting/arrears")
  String list(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) AlertLevel level,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "1") int page,
      Model model) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    Scope scope = scope(propertyId);
    Sort sortBy = Sort.parse(sort);
    boolean ascending = ascending(sortBy, dir);

    List<PropertySummary> options = new ArrayList<>(properties.findActive());
    scope.property().filter(p -> !p.active()).ifPresent(options::add);
    model.addAttribute("properties", options);
    model.addAttribute("propertyId", scope.propertyId());
    model.addAttribute("scopeName", scope.name());
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", DashboardView.GERMAN_DATE.format(date));
    model.addAttribute("levels", Arrays.asList(AlertLevel.values()).reversed());
    model.addAttribute("level", level);
    model.addAttribute("sort", sortBy.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute("sortLinks", sortLinks(sortBy, ascending));
    if (scope.unknown()) {
      model.addAttribute(
          "error",
          "Die gewählte Liegenschaft gibt es nicht. Angezeigt werden alle Liegenschaften.");
    }
    Optional<List<ArrearsEntry>> entries = load(scope.propertyId(), date);
    if (entries.isEmpty()) {
      model.addAttribute("info", LEDGER_NOT_READY);
      model.addAttribute("result", ArrearsView.page(List.of(), 1));
      return "reporting/arrears";
    }
    model.addAttribute(
        "result",
        ArrearsView.page(ArrearsView.filterAndSort(entries.get(), level, sortBy, ascending), page));
    return "reporting/arrears";
  }

  @GetMapping("/reporting/arrears/export")
  ResponseEntity<byte[]> export(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) AlertLevel level,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      Principal principal) {
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    Scope scope = scope(propertyId);
    Sort sortBy = Sort.parse(sort);
    Optional<List<ArrearsEntry>> loaded = load(scope.propertyId(), date);
    if (loaded.isEmpty()) {
      // No file that could be mistaken for "no arrears": back to the page, which explains why.
      return ResponseEntity.status(HttpStatus.SEE_OTHER)
          .location(
              UriComponentsBuilder.fromPath("/reporting/arrears")
                  .queryParamIfPresent("propertyId", Optional.ofNullable(scope.propertyId()))
                  .queryParam("referenceDate", date)
                  .build()
                  .toUri())
          .build();
    }
    List<ArrearsEntry> entries =
        ArrearsView.filterAndSort(loaded.get(), level, sortBy, ascending(sortBy, dir));
    // F-81: exports of personal and financial data are logged with user and time.
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "ArrearsList", scope.propertyId(), principal.getName())
            .withDetails(
                Map.of(
                    "referenceDate", date.toString(),
                    "level", level == null ? "ALL" : level.name(),
                    "rows", Integer.toString(entries.size()))));
    byte[] body = ArrearsView.csv(entries, scope.name(), date).getBytes(StandardCharsets.UTF_8);
    byte[] withBom = new byte[UTF8_BOM.length + body.length];
    System.arraycopy(UTF8_BOM, 0, withBom, 0, UTF8_BOM.length);
    System.arraycopy(body, 0, withBom, UTF8_BOM.length, body.length);
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename("rueckstaende-" + date + ".csv")
                .build()
                .toString())
        .body(withBom);
  }

  /** Empty while the ledger cannot provide arrears yet (TODO #15: remove with the stub). */
  private Optional<List<ArrearsEntry>> load(Long propertyId, LocalDate date) {
    try {
      return Optional.of(arrears.arrears(propertyId, date));
    } catch (ArrearsUnavailableException e) {
      return Optional.empty();
    }
  }

  private static boolean ascending(Sort sort, String dir) {
    if ("asc".equalsIgnoreCase(dir)) {
      return true;
    }
    if ("desc".equalsIgnoreCase(dir)) {
      return false;
    }
    return sort.ascendingByDefault();
  }

  /** Per column: the direction a click on its header leads to (the other one if it is active). */
  private static Map<String, SortLink> sortLinks(Sort active, boolean ascending) {
    return Arrays.stream(Sort.values())
        .map(s -> {
          boolean nextAscending = s == active ? !ascending : s.ascendingByDefault();
          String marker = s != active ? "" : ascending ? " ▲" : " ▼";
          return new SortLink(s.param(), nextAscending ? "asc" : "desc", marker);
        })
        .collect(Collectors.toMap(SortLink::sort, link -> link));
  }

  /** A column header link; {@code marker} shows the active sort and its direction. */
  record SortLink(String sort, String dir, String marker) {}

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
