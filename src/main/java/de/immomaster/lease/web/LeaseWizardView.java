package de.immomaster.lease.web;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.UsageSegment;
import de.immomaster.lease.web.LeaseWizardForm.PartyRow;
import de.immomaster.lease.web.LeaseWizardForm.UnitRow;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Everything the wizard shows besides the form fields: the select lists, the side panels of step 1
 * („Belegung“, „Freie Einheiten“, figure 9) and the figures of the summary (UC-04 step 8).
 */
@Component
class LeaseWizardView {

  static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yy");
  private static final int MONTHS_BEFORE_START = 11;
  private static final int MONTHS_AFTER_START = 7;
  private static final int MAX_FREE_UNITS = 5;
  private static final int MAX_SEARCH_RESULTS = 20;
  private static final int AREA_SCALE = 10;

  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final PersonService persons;
  private final LeaseService leases;
  private final OccupancyService occupancy;

  LeaseWizardView(
      PropertyService properties,
      RentalUnitService rentalUnits,
      PersonService persons,
      LeaseService leases,
      OccupancyService occupancy) {
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.persons = persons;
    this.leases = leases;
    this.occupancy = occupancy;
  }

  /** A rental unit in a select list, e.g. "EG_L – Wohnung, 58 m²". */
  record UnitOption(long id, String code, String label, String typeLabel, BigDecimal livingArea) {}

  /** A person in the party list or the search results. */
  record PersonOption(long id, String name) {}

  /** A bar of the occupancy timeline, positioned in percent of the shown period. */
  record Bar(double left, double width, String label) {}

  /**
   * The occupancy of one unit around the planned start („Belegung EG_L“): existing leases as bars,
   * the planned term as a dashed bar.
   */
  record Timeline(
      String unitCode,
      List<Bar> leases,
      Bar planned,
      boolean conflict,
      String from,
      String start,
      double startLeft,
      String to) {}

  /** The figures of the summary (UC-04 step 8, F-11 derived values). */
  record Figures(Money baseRent, Money prepayments, Money grossRent, String rentPerSquareMetre) {}

  /** What the confirmation after creating shows (UC-04 step 8). */
  record Created(
      LeaseSummary lease,
      String property,
      List<String> units,
      List<String> parties,
      Money baseRent,
      Figures figures) {}

  /**
   * The confirmation of a created lease: its number, units, parties and the figures of the first
   * month's conditions.
   *
   * @return empty if the lease doesn't exist
   */
  Optional<Created> created(long leaseId) {
    LeaseSummary lease = leases.findById(leaseId).orElse(null);
    if (lease == null || lease.propertyId() == null) {
      return Optional.empty();
    }
    List<UnitOption> options = unitOptions(lease.propertyId());
    Map<Long, BigDecimal> shares = new HashMap<>();
    leases.leaseDetailsOfProperty(lease.propertyId(), lease.term()).stream()
        .filter(d -> d.lease().id() == leaseId)
        .flatMap(d -> d.leaseUnits().stream())
        .forEach(u -> shares.merge(u.rentalUnitId(), u.share(), BigDecimal::add));
    Money base = null;
    List<Money> additional = new ArrayList<>();
    List<Money> prepayments = new ArrayList<>();
    for (MonthlyRentComponent c :
        leases.rentComponentsFor(leaseId, YearMonth.from(lease.startDate()))) {
      if (!c.validWithinMonth().contains(lease.startDate())) {
        continue;
      }
      switch (c.type()) {
        case BASE_RENT -> base = c.monthlyAmount();
        case ADDITIONAL_RENT -> additional.add(c.monthlyAmount());
        default -> prepayments.add(c.monthlyAmount());
      }
    }
    List<String> units =
        options.stream()
            .filter(o -> shares.containsKey(o.id()))
            .map(o -> o.label() + ", Anteil " + format(shares.get(o.id()), 0, 4))
            .toList();
    List<String> parties =
        List.copyOf(
            names(leases.partiesOf(leaseId).stream().map(p -> p.personId()).toList()).values());
    return Optional.of(
        new Created(
            lease,
            propertyLabel(lease.propertyId()),
            units,
            parties,
            base,
            figures(base, additional, prepayments, shares, options)));
  }

  List<PropertySummary> activeProperties() {
    return properties.findActive().stream()
        .sorted(Comparator.comparing(PropertySummary::name))
        .toList();
  }

  String propertyLabel(Long propertyId) {
    if (propertyId == null) {
      return null;
    }
    return properties.findById(propertyId).map(p -> p.name() + addressSuffix(p)).orElse(null);
  }

  private static String addressSuffix(PropertySummary property) {
    return property.address() == null || property.address().city() == null
        ? ""
        : ", " + property.address().city();
  }

  /** The units of the property (BR-01: only those), ordered by code. */
  List<UnitOption> unitOptions(Long propertyId) {
    if (propertyId == null) {
      return List.of();
    }
    return rentalUnits.findByProperty(propertyId).stream()
        .sorted(Comparator.comparing(RentalUnitSummary::code))
        .map(LeaseWizardView::option)
        .toList();
  }

  private static UnitOption option(RentalUnitSummary unit) {
    String type = typeLabel(unit.unitType());
    String area = unit.livingArea() == null ? "" : ", " + format(unit.livingArea(), 0, 2) + " m²";
    return new UnitOption(
        unit.id(), unit.code(), unit.code() + " – " + type + area, type, unit.livingArea());
  }

  static String typeLabel(UnitType type) {
    return switch (type) {
      case APARTMENT -> "Wohnung";
      case GARAGE -> "Garage";
      case PARKING_SPACE -> "Stellplatz";
      case STORAGE -> "Speicher/Keller";
      case OTHER -> "sonstige Einheit";
    };
  }

  /** Names of the parties in the form, by person ID as text (the form's value). */
  Map<String, String> partyNames(List<PartyRow> rows) {
    List<Long> ids = rows.stream().map(r -> id(r.getPersonId())).filter(Objects::nonNull).toList();
    Map<String, String> result = new HashMap<>();
    names(ids).forEach((id, name) -> result.put(String.valueOf(id), name));
    return result;
  }

  private Map<Long, String> names(Collection<Long> personIds) {
    if (personIds.isEmpty()) {
      return Map.of();
    }
    return persons.findByIds(personIds).stream()
        .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName, (a, b) -> a));
  }

  /** Persons matching the search text, without those already added. */
  List<PersonOption> searchPersons(String query, List<PartyRow> added) {
    if (query == null || query.isBlank()) {
      return List.of();
    }
    Set<Long> addedIds = new HashSet<>();
    added.forEach(r -> addedIds.add(id(r.getPersonId())));
    return persons.search(query.strip(), MAX_SEARCH_RESULTS).stream()
        .filter(p -> !addedIds.contains(p.id()))
        .map(p -> new PersonOption(p.id(), p.displayName()))
        .toList();
  }

  /**
   * The occupancy timeline of a unit around the planned start, or {@code null} without unit or
   * start. Shows 11 months before to 7 months after the start, as in figure 9.
   */
  Timeline timeline(UnitOption unit, LocalDate start, LocalDate end, boolean conflict) {
    if (unit == null || start == null) {
      return null;
    }
    LocalDate from = start.minusMonths(MONTHS_BEFORE_START).withDayOfMonth(1);
    LocalDate to = start.plusMonths(MONTHS_AFTER_START).withDayOfMonth(1).minusDays(1);
    double days = ChronoUnit.DAYS.between(from, to) + 1.0;
    Map<Long, String> labels = new HashMap<>();
    List<Bar> bars = new ArrayList<>();
    for (UsageSegment segment :
        occupancy.usageSegments(List.of(unit.id()), DateRange.of(from, to))) {
      if (segment.isVacant()) {
        continue;
      }
      String label =
          segment.occupants().stream()
              .map(o -> labels.computeIfAbsent(o.leaseId(), this::leaseLabel))
              .distinct()
              .collect(Collectors.joining(", "));
      bars.add(bar(segment.period().start(), segment.period().end(), from, days, label));
    }
    LocalDate plannedEnd = end == null || end.isAfter(to) ? to : end;
    Bar planned =
        start.isAfter(to)
            ? null
            : bar(start, plannedEnd, from, days, "ab " + start.format(DATE).substring(0, 6));
    double startLeft = ChronoUnit.DAYS.between(from, start) * 100.0 / days;
    return new Timeline(
        unit.code(),
        mergeNeighbours(bars),
        planned,
        conflict,
        from.format(SHORT_DATE),
        start.format(SHORT_DATE),
        Math.min(startLeft, 100),
        to.format(SHORT_DATE));
  }

  /** Segments split by another unit's dates show the same lease twice; join them. */
  private static List<Bar> mergeNeighbours(List<Bar> bars) {
    List<Bar> merged = new ArrayList<>();
    for (Bar bar : bars) {
      Bar last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
      if (last != null
          && last.label().equals(bar.label())
          && Math.abs(last.left() + last.width() - bar.left()) < 0.01) {
        merged.set(
            merged.size() - 1, new Bar(last.left(), last.width() + bar.width(), last.label()));
      } else {
        merged.add(bar);
      }
    }
    return merged;
  }

  private static Bar bar(
      LocalDate start, LocalDate end, LocalDate from, double days, String label) {
    double left = ChronoUnit.DAYS.between(from, start) * 100.0 / days;
    double width = (ChronoUnit.DAYS.between(start, end) + 1) * 100.0 / days;
    return new Bar(Math.max(left, 0), Math.min(width, 100 - Math.max(left, 0)), label);
  }

  private String leaseLabel(long leaseId) {
    String number = leases.findById(leaseId).map(LeaseSummary::leaseNumber).orElse("Vertrag");
    List<Long> personIds = leases.partiesOf(leaseId).stream().map(p -> p.personId()).toList();
    String names = String.join(", ", names(personIds).values());
    return names.isEmpty() ? number : number + " · " + names;
  }

  /**
   * Units of the property that are rentable on the start and held by no lease during the planned
   * term („Freie Einheiten zum …“). Drafts are not counted, like in the usage segments.
   */
  List<UnitOption> freeUnits(
      List<UnitOption> options, Collection<Long> chosen, LocalDate start, LocalDate end) {
    if (start == null || options.isEmpty()) {
      return List.of();
    }
    Map<Long, UnitOption> candidates = new LinkedHashMap<>();
    options.stream().filter(o -> !chosen.contains(o.id())).forEach(o -> candidates.put(o.id(), o));
    if (candidates.isEmpty()) {
      return List.of();
    }
    Map<Long, RentalUnitSummary> units =
        rentalUnits.findByIds(candidates.keySet()).stream()
            .collect(Collectors.toMap(RentalUnitSummary::id, Function.identity()));
    Set<Long> held = new HashSet<>();
    for (UsageSegment segment :
        occupancy.usageSegments(candidates.keySet(), new DateRange(start, end))) {
      if (!segment.isVacant()) {
        held.add(segment.rentalUnitId());
      }
    }
    return candidates.values().stream()
        .filter(o -> !held.contains(o.id()))
        .filter(o -> units.containsKey(o.id()))
        .filter(o -> units.get(o.id()).isRentableOn(start) && !units.get(o.id()).isBlockedOn(start))
        .limit(MAX_FREE_UNITS)
        .toList();
  }

  /**
   * Prepayments, gross rent (Warmmiete) and base rent per m² of the entered conditions; €/m² only
   * if the units have a living area. Each area counts with the lease unit's share.
   */
  static Figures figures(
      Money baseRent,
      Collection<Money> additionalRents,
      Collection<Money> prepayments,
      Map<Long, BigDecimal> sharesByUnit,
      List<UnitOption> options) {
    Money prepaymentTotal = Money.sum(prepayments.stream().filter(Objects::nonNull).toList());
    Money gross =
        Money.sum(additionalRents.stream().filter(Objects::nonNull).toList())
            .plus(prepaymentTotal)
            .plus(baseRent == null ? Money.ZERO : baseRent);
    BigDecimal area = BigDecimal.ZERO;
    for (UnitOption option : options) {
      BigDecimal share = sharesByUnit.get(option.id());
      if (share != null && option.livingArea() != null) {
        area = area.add(option.livingArea().multiply(share));
      }
    }
    String perSquareMetre =
        baseRent == null || area.signum() == 0
            ? null
            : format(baseRent.amount().divide(area, AREA_SCALE, RoundingMode.HALF_UP), 2, 2)
                + " €/m²";
    return new Figures(
        baseRent == null ? null : baseRent.rounded(),
        prepaymentTotal.rounded(),
        gross.rounded(),
        perSquareMetre);
  }

  static String format(BigDecimal value, int minDecimals, int maxDecimals) {
    DecimalFormat format =
        new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    format.setMinimumFractionDigits(minDecimals);
    format.setMaximumFractionDigits(maxDecimals);
    format.setRoundingMode(RoundingMode.HALF_UP);
    return format.format(value);
  }

  /** The chosen rental unit IDs of the form, in order. */
  static List<Long> chosenUnitIds(List<UnitRow> rows) {
    return rows.stream().map(r -> id(r.getRentalUnitId())).filter(Objects::nonNull).toList();
  }

  static Long id(String text) {
    try {
      return text == null || text.isBlank() ? null : Long.valueOf(text.strip());
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
