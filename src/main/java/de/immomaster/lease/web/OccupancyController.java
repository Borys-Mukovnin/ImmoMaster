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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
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
 * property at a reference date (F-03) with filters by unit type and status, search, sortable
 * columns and 25 rows per page (spec 3.5), plus the lease history per unit. Read-only for all three
 * roles.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class OccupancyController {

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  /** Rows per page (spec 3.5). */
  static final int PAGE_SIZE = 25;

  /** Far beyond any real page; the pagination fragment handles a page after the last one. */
  private static final int MAX_PAGE = 1_000_000;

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
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    PropertySummary property =
        properties
            .findById(propertyId)
            .orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Liegenschaft nicht gefunden"));
    LocalDate date = referenceDate != null ? referenceDate : LocalDate.now(clock);
    UnitType chosenType = parse(UnitType.class, type);
    UnitStatus chosenStatus = parse(UnitStatus.class, status);
    Sort sortBy = Sort.parse(sort);
    boolean ascending = !"desc".equalsIgnoreCase(dir);
    int chosenPage = Math.clamp(page, 0, MAX_PAGE);

    List<UnitOccupancy> all = overview.overview(propertyId, date);
    List<UnitOccupancy> matching =
        all.stream()
            .filter(u -> chosenType == null || u.unitType() == chosenType)
            .filter(u -> chosenStatus == null || u.status() == chosenStatus)
            .filter(u -> u.matches(q))
            .sorted(sortBy.comparator(ascending))
            .toList();
    int from = Math.min(chosenPage * PAGE_SIZE, matching.size());
    int to = Math.min(matching.size(), from + PAGE_SIZE);
    List<Row> rows = matching.subList(from, to).stream().map(Row::of).toList();

    model.addAttribute("property", property);
    model.addAttribute("referenceDate", date);
    model.addAttribute("referenceDateText", date.format(GERMAN_DATE));
    model.addAttribute("types", Arrays.stream(UnitType.values()).map(Option::of).toList());
    model.addAttribute("statuses", Arrays.stream(UnitStatus.values()).map(Option::of).toList());
    model.addAttribute("type", chosenType == null ? "" : chosenType.name());
    model.addAttribute("status", chosenStatus == null ? "" : chosenStatus.name());
    model.addAttribute("q", q == null ? "" : q);
    model.addAttribute("sort", sortBy.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute("columns", columns(sortBy, ascending));
    model.addAttribute("rows", rows);
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PAGE_SIZE);
    model.addAttribute("total", matching.size());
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

  /** The sortable columns of the list (spec 3.5). */
  enum Sort {
    CODE,
    TYPE,
    AREA,
    STATUS,
    TENANT;

    String param() {
      return name().toLowerCase(Locale.ROOT);
    }

    /** Parses the request parameter; unknown or missing values sort by unit code. */
    static Sort parse(String value) {
      if (value != null) {
        for (Sort sort : values()) {
          if (sort.param().equalsIgnoreCase(value.strip())) {
            return sort;
          }
        }
      }
      return CODE;
    }

    /**
     * The order of this column. Equal values are ordered by unit code and id, so pages never
     * overlap. Units without a living area or a tenant stay last in both directions.
     */
    Comparator<UnitOccupancy> comparator(boolean ascending) {
      Comparator<UnitOccupancy> order =
          switch (this) {
            case CODE -> OccupancySorting.byText(UnitOccupancy::code, ascending);
            case TYPE ->
                Comparator.comparing(
                    UnitOccupancy::unitType,
                    ascending ? Comparator.naturalOrder() : Comparator.reverseOrder());
            case AREA ->
                Comparator.comparing(
                    UnitOccupancy::livingArea,
                    ascending
                        ? Comparator.nullsLast(Comparator.naturalOrder())
                        : Comparator.nullsLast(Comparator.reverseOrder()));
            case STATUS ->
                OccupancySorting.byText(unit -> STATUS_LABELS.get(unit.status()), ascending);
            case TENANT -> OccupancySorting.byText(OccupancyController::tenants, ascending);
          };
      return order
          .thenComparing(UnitOccupancy::code, String.CASE_INSENSITIVE_ORDER)
          .thenComparingLong(UnitOccupancy::rentalUnitId);
    }
  }

  /** The current tenants of a unit as shown in the list; blank if it has none. */
  private static String tenants(UnitOccupancy unit) {
    return String.join(
        "; ", unit.current().stream().map(l -> String.join(", ", l.tenants())).toList());
  }

  /** One column heading of the list; a column that cannot be sorted has {@code sort == null}. */
  record Column(String label, String sort, String dir, String aria, String mark, boolean end) {}

  /**
   * The headings in display order, each with its sort link; the active column links to the other
   * direction.
   */
  private static List<Column> columns(Sort active, boolean ascending) {
    return List.of(
        sortable("Einheit", Sort.CODE, active, ascending, false),
        sortable("Typ", Sort.TYPE, active, ascending, false),
        plain("Lage"),
        sortable("Fläche", Sort.AREA, active, ascending, true),
        sortable("Status", Sort.STATUS, active, ascending, false),
        sortable("Mieter", Sort.TENANT, active, ascending, false),
        plain("Vertrag"),
        plain("Vertragsende"));
  }

  private static Column sortable(
      String label, Sort column, Sort active, boolean ascending, boolean end) {
    if (column != active) {
      return new Column(label, column.param(), "asc", null, "", end);
    }
    return ascending
        ? new Column(label, column.param(), "desc", "ascending", " ▲", end)
        : new Column(label, column.param(), "asc", "descending", " ▼", end);
  }

  private static Column plain(String label) {
    return new Column(label, null, null, null, "", false);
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
          OccupancyController.tenants(unit),
          String.join(", ", current.stream().map(LeaseLine::leaseNumber).toList()),
          String.join(", ", current.stream().map(LeaseLine::end).toList()),
          unit.history().stream().map(LeaseLine::of).toList());
    }
  }
}
