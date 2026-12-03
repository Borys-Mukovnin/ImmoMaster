package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The settlement engine (Abrechnungs-Engine, F-42): pure calculation per spec 2.1.5, without Spring
 * or database access. Stateless and thread-safe.
 *
 * <p>Implemented so far: settlement period days (R-01), usage segments including vacancy (R-02,
 * E-04), key units per segment (R-03) with degree days (R-04) and total units (R-05), cost shares
 * per cost item, heating and CO2 allocation and control totals (R-06, R-07, R-09, R-13), cost
 * share, prepayments and balance per party with the totals and key figures (R-11, R-12, R-15,
 * E-02). Use {@link #settle} for the complete result.
 */
public final class SettlementEngine {

  private static final Comparator<UsageSegment> RESULT_ORDER =
      Comparator.comparingLong(UsageSegment::rentalUnitId)
          .thenComparing(s -> s.range().start())
          .thenComparing(s -> s.leaseId() == null ? Long.MAX_VALUE : s.leaseId());

  /**
   * Runs the whole engine: usage segments and key units ({@link #calculate}), cost allocation
   * ({@link #allocateCosts}), then cost share, prepayments and balance per party and the totals.
   *
   * <p>Per party: cost share = Σ unrounded shares rounded HALF_UP to cents (R-12); balance = VZ_IST
   * − cost share (R-11), VZ_SOLL is informative (E-02); effective prepayment per month = cost share
   * / usage days × Tage_P / 12 (R-15). Parties are the leases with usage in the period and the
   * leases with prepayments. Allocation problems do not stop the calculation; they are in {@link
   * SettlementCalculation#allocation()} and block the release.
   *
   * @param input the data of one settlement period, including the prepayments (F-43)
   * @return the complete calculation
   * @throws IllegalArgumentException as {@link #calculate}
   */
  public SettlementCalculation settle(SettlementInput input) {
    SettlementResult result = calculate(input);
    return new PartyBalancer(input, result, allocateCosts(input, result)).settle();
  }

  /**
   * Runs the first engine steps: usage segments and key units.
   *
   * @param input the data of one settlement period
   * @return the segments and key units
   * @throws IllegalArgumentException if the input is inconsistent (see {@link
   *     #usageSegments(SettlementInput)}), a WVZ value has no matching usage, or a degree-day table
   *     is missing for a year of the period
   */
  public SettlementResult calculate(SettlementInput input) {
    List<UsageSegment> segments = usageSegments(input);
    return new SettlementResult(
        periodDays(input.period()), segments, new KeyUnitCalculator(input).calculate(segments));
  }

  /**
   * Allocates the costs to the parties and the vacancy and checks the control totals.
   *
   * <p>Ordinary cost items are allocated by their own key: Umlagebetrag = Σ invoices × factor,
   * Anteil = Umlagebetrag × E / G_k (R-06). Cost types that may not be passed on to tenants are
   * skipped. Items flagged "heating" are not allocated on their own; the heating costs come from
   * {@link de.immomaster.costs.HeatingCostSplit}: base costs by AGT or NHN, consumption costs by
   * the heat meters (key {@code WVZ}, R-07). The CO2 tenant share is split with the same v and
   * keys; the landlord share is reported separately (R-09). Problems such as G_k = 0 with an amount
   * &gt; 0 or a failed control total (R-13) are collected instead of thrown, so the pre-check can
   * show all of them.
   *
   * @param input the data of the settlement period
   * @param result the result of {@link #calculate} for the same input
   * @return the allocation with lines, CO2 landlord share and problems; amounts unrounded (R-12)
   */
  public CostAllocation allocateCosts(SettlementInput input, SettlementResult result) {
    return new CostAllocator(input, result).allocate();
  }

  /**
   * Tage_P = P_end − P_start + 1, i.e. 365 or 366 for a calendar year (R-01).
   *
   * @param period the settlement period, a closed range
   * @return the days of the period
   */
  public long periodDays(DateRange period) {
    return period.days();
  }

  /**
   * Builds the usage segments per R-02.
   *
   * <p>For every combination of lease unit and condition period that intersects P: a_start = latest
   * of all start dates and P_start, a_end = earliest of all end dates and P_end (open end = P_end);
   * Tage_a = a_end − a_start + 1 (E-04). Vacancy segments cover the free share of each unit (1 − Σ
   * shares &gt; 0) within P and the unit's availability, with 0 persons.
   *
   * @param input the data of one settlement period
   * @return all segments ordered by rental unit, start date and lease (vacancy last)
   * @throws IllegalArgumentException if a lease unit refers to an unknown rental unit, a lease has
   *     days in P without exactly one condition period, or the shares of a unit exceed 1 on a day
   */
  public List<UsageSegment> usageSegments(SettlementInput input) {
    DateRange period = input.period();
    Map<Long, EngineUnit> units =
        input.units().stream()
            .collect(
                Collectors.toMap(
                    EngineUnit::rentalUnitId,
                    Function.identity(),
                    (a, b) -> {
                      throw new IllegalArgumentException(
                          "rental unit " + a.rentalUnitId() + " is listed twice");
                    }));
    Map<Long, List<EngineConditionPeriod>> conditions =
        input.conditionPeriods().stream()
            .collect(Collectors.groupingBy(EngineConditionPeriod::leaseId));

    List<UsageSegment> segments = new ArrayList<>();
    for (EngineLeaseUnit leaseUnit : input.leaseUnits()) {
      EngineUnit unit = units.get(leaseUnit.rentalUnitId());
      if (unit == null) {
        throw new IllegalArgumentException(
            "lease unit "
                + leaseUnit.leaseUnitId()
                + " refers to unknown rental unit "
                + leaseUnit.rentalUnitId());
      }
      requireWithinAvailability(leaseUnit, unit, period);
      leaseUnit
          .active()
          .intersection(period)
          .ifPresent(inPeriod ->
              segments.addAll(
                  leaseSegments(
                      leaseUnit,
                      inPeriod,
                      conditions.getOrDefault(leaseUnit.leaseId(), List.of()))));
    }
    for (EngineUnit unit : input.units()) {
      segments.addAll(vacancySegments(unit, period, input.leaseUnits()));
    }
    segments.sort(RESULT_ORDER);
    return segments;
  }

  private static List<UsageSegment> leaseSegments(
      EngineLeaseUnit leaseUnit, DateRange inPeriod, List<EngineConditionPeriod> conditions) {
    List<UsageSegment> result = new ArrayList<>();
    for (EngineConditionPeriod condition : conditions) {
      Optional<DateRange> range = inPeriod.intersection(condition.valid());
      if (range.isPresent()) {
        result.add(
            new UsageSegment(
                leaseUnit.rentalUnitId(),
                leaseUnit.leaseId(),
                leaseUnit.leaseUnitId(),
                leaseUnit.share(),
                condition.householdSize(),
                range.get()));
      }
    }
    result.sort(Comparator.comparing(s -> s.range().start()));
    // The segments must tile the lease unit's days exactly: no gap and no overlap anywhere.
    LocalDate expectedStart = inPeriod.start();
    for (UsageSegment segment : result) {
      if (!segment.range().start().equals(expectedStart)) {
        throw missingConditionPeriod(leaseUnit, inPeriod);
      }
      expectedStart = segment.range().end().plusDays(1);
    }
    if (!expectedStart.equals(inPeriod.end().plusDays(1))) {
      throw missingConditionPeriod(leaseUnit, inPeriod);
    }
    return result;
  }

  /**
   * A lease unit may only use the unit while it is available (rentable from/until). Otherwise lease
   * days outside the availability would not be checked against the other shares (R-02).
   */
  private static void requireWithinAvailability(
      EngineLeaseUnit leaseUnit, EngineUnit unit, DateRange period) {
    if (unit.availability() == null) {
      return;
    }
    Optional<DateRange> used = leaseUnit.active().intersection(period);
    if (used.isEmpty()) {
      return;
    }
    DateRange days = used.get();
    if (!unit.availability().contains(days.start()) || !unit.availability().contains(days.end())) {
      throw new IllegalArgumentException(
          "lease unit "
              + leaseUnit.leaseUnitId()
              + " uses rental unit "
              + unit.rentalUnitId()
              + " outside its availability");
    }
  }

  private static IllegalArgumentException missingConditionPeriod(
      EngineLeaseUnit leaseUnit, DateRange inPeriod) {
    return new IllegalArgumentException(
        "lease "
            + leaseUnit.leaseId()
            + " needs exactly one condition period for every day of "
            + inPeriod.start()
            + " – "
            + inPeriod.end());
  }

  private static List<UsageSegment> vacancySegments(
      EngineUnit unit, DateRange period, List<EngineLeaseUnit> allLeaseUnits) {
    Optional<DateRange> available =
        unit.availability() == null
            ? Optional.of(period)
            : period.intersection(unit.availability());
    if (available.isEmpty()) {
      return List.of();
    }
    DateRange avail = available.get();
    List<EngineLeaseUnit> leaseUnits =
        allLeaseUnits.stream().filter(lu -> lu.rentalUnitId() == unit.rentalUnitId()).toList();

    // Elementary intervals: the free share is constant between two consecutive boundaries.
    TreeSet<LocalDate> boundaries = new TreeSet<>();
    boundaries.add(avail.start());
    boundaries.add(avail.end().plusDays(1));
    for (EngineLeaseUnit leaseUnit : leaseUnits) {
      addBoundary(boundaries, leaseUnit.active().start(), avail);
      if (leaseUnit.active().end() != null) {
        addBoundary(boundaries, leaseUnit.active().end().plusDays(1), avail);
      }
    }

    List<UsageSegment> result = new ArrayList<>();
    LocalDate from = null;
    for (LocalDate next : boundaries) {
      if (from != null) {
        LocalDate day = from;
        BigDecimal used =
            leaseUnits.stream()
                .filter(lu -> lu.active().contains(day))
                .map(EngineLeaseUnit::share)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (used.compareTo(BigDecimal.ONE) > 0) {
          throw new IllegalArgumentException(
              "shares of rental unit " + unit.rentalUnitId() + " exceed 1 on " + day);
        }
        BigDecimal free = BigDecimal.ONE.subtract(used);
        if (free.signum() > 0) {
          addOrExtendVacancy(
              result, unit.rentalUnitId(), free, DateRange.of(from, next.minusDays(1)));
        }
      }
      from = next;
    }
    return result;
  }

  private static void addBoundary(TreeSet<LocalDate> boundaries, LocalDate date, DateRange avail) {
    if (date.isAfter(avail.start()) && !date.isAfter(avail.end())) {
      boundaries.add(date);
    }
  }

  private static void addOrExtendVacancy(
      List<UsageSegment> result, long rentalUnitId, BigDecimal free, DateRange range) {
    if (!result.isEmpty()) {
      UsageSegment last = result.getLast();
      if (last.share().compareTo(free) == 0
          && last.range().end().plusDays(1).equals(range.start())) {
        result.set(
            result.size() - 1,
            new UsageSegment(
                rentalUnitId,
                null,
                null,
                free,
                0,
                DateRange.of(last.range().start(), range.end())));
        return;
      }
    }
    result.add(new UsageSegment(rentalUnitId, null, null, free, 0, range));
  }
}
