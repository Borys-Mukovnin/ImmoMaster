package de.immomaster.lease.web;

import de.immomaster.lease.OccupancyLease;
import de.immomaster.lease.OccupancyOverviewService;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.lease.UnitStatus;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

/**
 * Entry page "Mietverträge" with the properties, and the occupancy and status overview of a
 * property at a reference date (F-03) with filters by unit type and status, search and the lease
 * history per unit. Read-only for all three roles.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class OccupancyController {

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  static final Map<UnitStatus, String> STATUS_LABELS =
      Map.of(
          UnitStatus.RENTED, "vermietet",
          UnitStatus.TERMINATED, "gekündigt",
          UnitStatus.VACANT, "frei",
          UnitStatus.BLOCKED, "gesperrt");
  static final Map<UnitType, String> TYPE_LABELS =
      Map.of(
          UnitType.APARTMENT, "Wohnung",
          UnitType.GARAGE, "Garage",
          UnitType.PARKING_SPACE, "Stellplatz",
          UnitType.STORAGE, "Lager",
          UnitType.OTHER, "Sonstiges");

  private final OccupancyOverviewService overview;
  private final PropertyService properties;
  private final Clock clock;

  OccupancyController(
      OccupancyOverviewService overview, PropertyService properties, ObjectProvider<Clock> clock) {
    this.overview = overview;
    this.properties = properties;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/leases")
  String index(Model model) {
    model.addAttribute("properties", properties.findAll());
    return "lease/index";
  }

  @GetMapping("/properties/{propertyId}/occupancy")
  String occupancy(
      @PathVariable long propertyId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate referenceDate,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String q,
      Model model) {
    PropertySummary property =
        properties
            .findById(propertyId)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Liegenschaft nicht gefunden"));
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    UnitType chosenType = parse(UnitType.class, type);
    UnitStatus chosenStatus = parse(UnitStatus.class, status);

    List<UnitOccupancy> all = overview.overview(propertyId, date);
    List<Row> rows =
        all.stream()
            .filter(u -> chosenType == null || u.unitType() == chosenType)
            .filter(u -> chosenStatus == null || u.status() == chosenStatus)
            .filter(u -> u.matches(q))
            .map(Row::of)
            .toList();

    model.addAttribute("property", property);
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", date.format(GERMAN_DATE));
    model.addAttribute("types", Arrays.stream(UnitType.values()).map(Option::of).toList());
    model.addAttribute("statuses", Arrays.stream(UnitStatus.values()).map(Option::of).toList());
    model.addAttribute("type", chosenType == null ? "" : chosenType.name());
    model.addAttribute("status", chosenStatus == null ? "" : chosenStatus.name());
    model.addAttribute("q", q == null ? "" : q);
    model.addAttribute("rows", rows);
    model.addAttribute("counts", counts(all));
    return "lease/occupancy";
  }

  private static <E extends Enum<E>> E parse(Class<E> type, String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Enum.valueOf(type, value);
    } catch (IllegalArgumentException e) {
      return null; // unknown filter value from a hand-made URL: show everything
    }
  }

  static String counts(List<UnitOccupancy> all) {
    StringBuilder text =
        new StringBuilder(all.size() == 1 ? "1 Einheit" : all.size() + " Einheiten");
    for (UnitStatus s : UnitStatus.values()) {
      long n = all.stream().filter(u -> u.status() == s).count();
      text.append(" · ").append(n).append(' ').append(STATUS_LABELS.get(s));
    }
    return text.toString();
  }

  static String decimal(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /** A filter option. */
  record Option(String value, String label) {
    static Option of(UnitType type) {
      return new Option(type.name(), TYPE_LABELS.get(type));
    }

    static Option of(UnitStatus status) {
      return new Option(status.name(), STATUS_LABELS.get(status));
    }
  }

  /** A lease line for the template. */
  record LeaseLine(
      long leaseId, String leaseNumber, String tenants, String period, String share, String end) {
    static LeaseLine of(OccupancyLease lease) {
      String from = lease.period().start().format(GERMAN_DATE);
      String to =
          lease.period().end() == null ? "unbefristet" : lease.period().end().format(GERMAN_DATE);
      return new LeaseLine(
          lease.leaseId(),
          lease.leaseNumber(),
          lease.tenants().isEmpty() ? "–" : String.join(", ", lease.tenants()),
          from + " – " + to,
          decimal(lease.share()),
          lease.leaseEnd() == null ? "unbefristet" : lease.leaseEnd().format(GERMAN_DATE));
    }
  }

  /** A unit row for the template. */
  record Row(
      long id,
      String code,
      String type,
      String location,
      String livingArea,
      UnitStatus status,
      String statusLabel,
      String statusCss,
      String note,
      String tenants,
      String leaseNumbers,
      String leaseEnds,
      List<LeaseLine> history) {

    static Row of(UnitOccupancy unit) {
      String note = null;
      if (unit.status() == UnitStatus.BLOCKED) {
        note = unit.blockReason() != null ? unit.blockReason() : "nicht vermietbar";
      } else if (!unit.current().isEmpty() && unit.occupiedShare().compareTo(BigDecimal.ONE) < 0) {
        note = "Anteil " + decimal(unit.occupiedShare()) + " vermietet";
      }
      List<LeaseLine> current = unit.current().stream().map(LeaseLine::of).toList();
      return new Row(
          unit.rentalUnitId(),
          unit.code(),
          TYPE_LABELS.get(unit.unitType()),
          unit.location() == null ? "" : unit.location(),
          unit.livingArea() == null ? "" : decimal(unit.livingArea()) + " m²",
          unit.status(),
          STATUS_LABELS.get(unit.status()),
          switch (unit.status()) {
            case RENTED -> "text-bg-success";
            case TERMINATED -> "text-bg-warning";
            case VACANT -> "text-bg-secondary";
            case BLOCKED -> "text-bg-danger";
          },
          note,
          String.join("; ", current.stream().map(LeaseLine::tenants).toList()),
          String.join(", ", current.stream().map(LeaseLine::leaseNumber).toList()),
          String.join(", ", current.stream().map(LeaseLine::end).toList()),
          unit.history().stream().map(LeaseLine::of).toList());
    }
  }
}
