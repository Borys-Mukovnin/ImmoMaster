package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.OccupancyConflict;
import de.immomaster.lease.OccupancyConflictException;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.UsageSegment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.LongFunction;
import java.util.stream.Collectors;

/**
 * The occupancy rules (F-16, BR-03, E-10) on plain values, without database access, so they can be
 * unit tested day by day.
 */
final class OccupancyCalculator {

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private OccupancyCalculator() {}

  /**
   * A lease unit that holds a rental unit during a period: a stored one, or a planned one ({@code
   * leaseId == null}).
   *
   * @param period the lease unit's validity within the lease term
   */
  record Holding(
      Long leaseId,
      Long leaseUnitId,
      String leaseNumber,
      boolean draft,
      long rentalUnitId,
      BigDecimal share,
      DateRange period) {

    static Holding planned(PlannedOccupancy planned) {
      return new Holding(
          null, null, null, false, planned.rentalUnitId(), planned.share(), planned.period());
    }

    boolean isPlanned() {
      return leaseId == null;
    }
  }

  /** Days during which the same holdings are active. */
  private record Slice(DateRange period, List<Holding> active) {

    BigDecimal share() {
      return active.stream().map(Holding::share).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  /**
   * Rejects the planned holdings if, together with the stored ones, they occupy a rental unit by
   * more than 1 on any day. Per rental unit the first such run of days is reported.
   *
   * @param stored the stored holdings of the affected rental units (other leases only)
   * @param planned the holdings about to be saved
   * @param unitCode the code of a rental unit for the message
   * @throws OccupancyConflictException on a conflict
   */
  static void check(
      Collection<Holding> stored,
      Collection<PlannedOccupancy> planned,
      LongFunction<String> unitCode) {
    Map<Long, List<Holding>> byUnit = new LinkedHashMap<>();
    for (PlannedOccupancy p : planned) {
      byUnit.computeIfAbsent(p.rentalUnitId(), id -> new ArrayList<>()).add(Holding.planned(p));
    }
    for (Holding h : stored) {
      List<Holding> ofUnit = byUnit.get(h.rentalUnitId());
      if (ofUnit != null) {
        ofUnit.add(h);
      }
    }
    List<OccupancyConflict> conflicts = new ArrayList<>();
    List<String> messages = new ArrayList<>();
    byUnit.forEach((unitId, holdings) ->
        firstOverOccupied(holdings)
            .ifPresent(slice -> {
              String code = unitCode.apply(unitId);
              List<OccupancyConflict> found =
                  slice.active().stream()
                      .filter(h -> !h.isPlanned())
                      .sorted(
                          Comparator.comparing((Holding h) -> h.period().start())
                              .thenComparing(Holding::leaseUnitId))
                      .map(h -> conflict(code, h))
                      .toList();
              conflicts.addAll(found);
              messages.add(message(code, slice, found));
            }));
    if (!messages.isEmpty()) {
      throw new OccupancyConflictException(String.join(" ", messages), conflicts);
    }
  }

  /**
   * Splits the period into usage segments per rental unit; days without a holding become vacant
   * segments (E-10).
   *
   * @param rentalUnitIds the rental units, in output order
   * @param holdings the holdings to count
   * @param period the period to cover
   * @return the segments of each unit, covering the whole period
   */
  static List<UsageSegment> usageSegments(
      Collection<Long> rentalUnitIds, Collection<Holding> holdings, DateRange period) {
    Map<Long, List<Holding>> byUnit =
        holdings.stream().collect(Collectors.groupingBy(Holding::rentalUnitId));
    List<UsageSegment> result = new ArrayList<>();
    for (Long unitId : rentalUnitIds) {
      for (Slice slice : slices(byUnit.getOrDefault(unitId, List.of()), period)) {
        result.add(
            new UsageSegment(
                unitId,
                slice.period(),
                slice.active().stream()
                    .sorted(Comparator.comparing(Holding::leaseUnitId))
                    .map(h -> new UsageSegment.Occupant(h.leaseId(), h.leaseUnitId(), h.share()))
                    .toList()));
      }
    }
    return result;
  }

  /** The first run of days on which a planned holding is active and the shares exceed 1. */
  private static Optional<Slice> firstOverOccupied(List<Holding> holdings) {
    DateRange span = span(holdings.stream().filter(Holding::isPlanned).toList());
    return slices(holdings, span).stream()
        .filter(s -> s.active().stream().anyMatch(Holding::isPlanned))
        .filter(s -> s.share().compareTo(BigDecimal.ONE) > 0)
        .findFirst();
  }

  /** From the earliest start to the latest end (open if any is open). */
  private static DateRange span(List<Holding> holdings) {
    LocalDate start =
        holdings.stream().map(h -> h.period().start()).min(LocalDate::compareTo).get();
    boolean open = holdings.stream().anyMatch(h -> h.period().end() == null);
    LocalDate end =
        open ? null : holdings.stream().map(h -> h.period().end()).max(LocalDate::compareTo).get();
    return new DateRange(start, end);
  }

  /**
   * Cuts the window at every day a holding starts or the day after it ends, so within a slice the
   * same holdings are active. The slices cover the whole window.
   */
  private static List<Slice> slices(Collection<Holding> holdings, DateRange window) {
    record InWindow(Holding holding, DateRange days) {}
    List<InWindow> inWindow = new ArrayList<>();
    TreeSet<LocalDate> cuts = new TreeSet<>();
    cuts.add(window.start());
    for (Holding h : holdings) {
      h.period()
          .intersection(window)
          .ifPresent(days -> {
            inWindow.add(new InWindow(h, days));
            cuts.add(days.start());
            if (days.end() != null) {
              cuts.add(days.end().plusDays(1));
            }
          });
    }
    if (window.end() != null) {
      cuts.add(window.end().plusDays(1));
    }
    List<LocalDate> points = List.copyOf(cuts);
    List<Slice> slices = new ArrayList<>();
    for (int i = 0; i < points.size(); i++) {
      LocalDate start = points.get(i);
      if (window.end() != null && start.isAfter(window.end())) {
        break;
      }
      LocalDate end = i + 1 < points.size() ? points.get(i + 1).minusDays(1) : null;
      List<Holding> active =
          inWindow.stream().filter(w -> w.days().contains(start)).map(InWindow::holding).toList();
      slices.add(new Slice(new DateRange(start, end), active));
    }
    return slices;
  }

  private static OccupancyConflict conflict(String unitCode, Holding h) {
    return new OccupancyConflict(
        h.rentalUnitId(), unitCode, h.leaseId(), h.leaseNumber(), h.draft(), h.period(), h.share());
  }

  /** German hint per UC-04 7a. */
  private static String message(String unitCode, Slice slice, List<OccupancyConflict> found) {
    if (found.isEmpty()) {
      return "Einheit "
          + unitCode
          + " ist in diesem Vertrag "
          + range(slice.period())
          + " mehrfach mit zusammen mehr als dem vollen Anteil belegt.";
    }
    String holders =
        found.stream()
            .map(c ->
                range(c.period())
                    + " durch "
                    + (c.draft() ? "Vertragsentwurf " : "Vertrag ")
                    + c.leaseNumber()
                    + (c.share().compareTo(BigDecimal.ONE) < 0
                        ? " (Anteil " + germanDecimal(c.share()) + ")"
                        : ""))
            .collect(Collectors.joining(" und "));
    return "Einheit " + unitCode + " ist " + holders + " belegt.";
  }

  private static String range(DateRange period) {
    return "vom "
        + DATE.format(period.start())
        + " bis "
        + (period.end() == null ? "unbefristet" : DATE.format(period.end()));
  }

  private static String germanDecimal(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }
}
