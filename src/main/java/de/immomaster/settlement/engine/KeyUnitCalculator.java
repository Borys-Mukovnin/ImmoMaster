package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Key units per segment (R-03) with degree days per R-04. Package-private helper of {@link
 * SettlementEngine}.
 */
final class KeyUnitCalculator {

  private static final BigDecimal FIFTEEN = BigDecimal.valueOf(15);

  private final Map<Long, EngineUnit> units;
  private final List<DegreeDayTable> degreeDayTables;
  private final Map<Long, BigDecimal> leaseUnitReadings = new HashMap<>();
  private final Map<Long, BigDecimal> vacancyReadings = new HashMap<>();

  KeyUnitCalculator(SettlementInput input) {
    this.units =
        input.units().stream()
            .collect(Collectors.toMap(EngineUnit::rentalUnitId, Function.identity()));
    this.degreeDayTables = input.degreeDayTables();
    for (ConsumptionReadingSummary reading : input.consumptionReadings()) {
      Map<Long, BigDecimal> target = reading.isVacancy() ? vacancyReadings : leaseUnitReadings;
      long key = reading.isVacancy() ? reading.rentalUnitId() : reading.leaseUnitId();
      target.merge(key, reading.value(), BigDecimal::add);
    }
  }

  /**
   * Calculates the units of all segments.
   *
   * <p>WVZ: a recorded value belongs to a lease unit (or to the vacancy of a rental unit), not to a
   * segment. It is assigned once, to the first segment of that lease unit (or the first vacancy
   * segment of the unit); further segments of the same lease unit get 0. A recorded value without a
   * matching segment is an error, because it would silently drop consumption from the total.
   *
   * @param segments the segments in result order
   * @return the key units per segment, same order
   * @throws IllegalArgumentException if a WVZ value has no segment or a degree-day table is missing
   *     for a year of a segment
   */
  List<SegmentKeyUnits> calculate(List<UsageSegment> segments) {
    Set<Long> wvzAssignedLeaseUnits = new HashSet<>();
    Set<Long> wvzAssignedVacancies = new HashSet<>();
    List<SegmentKeyUnits> result = new ArrayList<>();
    for (UsageSegment segment : segments) {
      EngineUnit unit = units.get(segment.rentalUnitId());
      Map<AllocationMethod, BigDecimal> keyUnits = new EnumMap<>(AllocationMethod.class);
      BigDecimal days = BigDecimal.valueOf(segment.days());
      BigDecimal area = unit.livingArea().multiply(segment.share());
      BigDecimal persons = BigDecimal.valueOf(segment.householdSize());

      keyUnits.put(AllocationMethod.NHN, area.multiply(days));
      BigDecimal areaUnits = area.divide(FIFTEEN, 0, RoundingMode.CEILING);
      keyUnits.put(AllocationMethod.MSE, areaUnits.add(persons).multiply(days));
      keyUnits.put(AllocationMethod.PNZ, persons.multiply(days));
      keyUnits.put(
          AllocationMethod.AWE,
          unit.unitType() == UnitType.APARTMENT ? segment.share().multiply(days) : BigDecimal.ZERO);
      if (!degreeDayTables.isEmpty()) {
        keyUnits.put(AllocationMethod.AGT, area.multiply(degreeDays(segment.range())));
      }
      keyUnits.put(AllocationMethod.WVZ, wvz(segment, wvzAssignedLeaseUnits, wvzAssignedVacancies));
      result.add(new SegmentKeyUnits(segment, keyUnits));
    }
    requireAllReadingsAssigned(wvzAssignedLeaseUnits, wvzAssignedVacancies);
    return result;
  }

  private BigDecimal wvz(UsageSegment segment, Set<Long> leaseUnitsDone, Set<Long> vacanciesDone) {
    if (segment.isVacancy()) {
      BigDecimal value = vacancyReadings.get(segment.rentalUnitId());
      return value != null && vacanciesDone.add(segment.rentalUnitId()) ? value : BigDecimal.ZERO;
    }
    BigDecimal value = leaseUnitReadings.get(segment.leaseUnitId());
    return value != null && leaseUnitsDone.add(segment.leaseUnitId()) ? value : BigDecimal.ZERO;
  }

  private void requireAllReadingsAssigned(Set<Long> leaseUnitsDone, Set<Long> vacanciesDone) {
    for (Long leaseUnitId : leaseUnitReadings.keySet()) {
      if (!leaseUnitsDone.contains(leaseUnitId)) {
        throw new IllegalArgumentException(
            "WVZ value for lease unit " + leaseUnitId + " that has no usage in the period");
      }
    }
    for (Long rentalUnitId : vacancyReadings.keySet()) {
      if (!vacanciesDone.contains(rentalUnitId)) {
        throw new IllegalArgumentException(
            "WVZ value for vacancy of rental unit " + rentalUnitId + " that was never vacant");
      }
    }
  }

  /**
   * Degree days of a range per R-04, using for each calendar year the table valid in that year.
   *
   * @param range a closed range
   * @return the degree days in per mille
   * @throws IllegalArgumentException if no table is valid for one of its years
   */
  BigDecimal degreeDays(DateRange range) {
    BigDecimal total = BigDecimal.ZERO;
    for (DateRange yearPart : range.splitByYear()) {
      int year = yearPart.start().getYear();
      DegreeDayTable table =
          degreeDayTables.stream()
              .filter(t -> t.validFromYear() <= year)
              .reduce((a, b) -> a.validFromYear() >= b.validFromYear() ? a : b)
              .orElseThrow(
                  () -> new IllegalArgumentException("no degree-day table valid in " + year));
      total = total.add(table.degreeDays(yearPart));
    }
    return total;
  }
}
