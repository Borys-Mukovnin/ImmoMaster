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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Key units per segment (R-03) with degree days per R-04. Package-private helper of {@link
 * SettlementEngine}.
 */
final class KeyUnitCalculator {

  private static final BigDecimal FIFTEEN = BigDecimal.valueOf(15);

  /** A recorded consumption value: per WVZ key, for a lease unit or the vacancy of a unit. */
  private record ReadingKey(String keyCode, boolean vacancy, long id) {}

  private final Map<Long, EngineUnit> units;
  private final List<DegreeDayTable> degreeDayTables;
  private final Map<ReadingKey, BigDecimal> readings = new HashMap<>();

  KeyUnitCalculator(SettlementInput input) {
    this.units =
        input.units().stream()
            .collect(Collectors.toMap(EngineUnit::rentalUnitId, Function.identity()));
    this.degreeDayTables = input.degreeDayTables();
    for (ConsumptionReadingSummary reading : input.consumptionReadings()) {
      ReadingKey key =
          new ReadingKey(
              reading.allocationKeyCode(),
              reading.isVacancy(),
              reading.isVacancy() ? reading.rentalUnitId() : reading.leaseUnitId());
      readings.merge(key, reading.value(), BigDecimal::add);
    }
  }

  /**
   * Calculates the units of all segments.
   *
   * <p>Persons (MSE, PNZ) only count on segments of apartments; other units of a lease (parking
   * space, garage, storage) contribute their area only.
   *
   * <p>WVZ: a recorded value belongs to a WVZ allocation key and a lease unit (or the vacancy of a
   * rental unit), not to a segment. It is assigned once, to the first segment of that lease unit
   * (or the first vacancy segment of the unit); further segments get 0. Values are kept per key
   * code, because several keys may use the WVZ method (e.g. heat and water meters). A value other
   * than 0 without a matching segment is an error, because it would silently drop consumption.
   *
   * <p>AGT: only calculated if a degree-day table is valid for every year touched by a segment;
   * otherwise AGT is left out and requesting it fails (the pre-check F-41 reports the gap).
   *
   * @param segments the segments in result order
   * @return the key units per segment, same order
   * @throws IllegalArgumentException if a WVZ value other than 0 has no segment
   */
  List<SegmentKeyUnits> calculate(List<UsageSegment> segments) {
    boolean agtAvailable =
        segments.stream().allMatch(s -> degreeDaysIfAvailable(s.range()).isPresent());
    Set<ReadingKey> assigned = new HashSet<>();
    List<SegmentKeyUnits> result = new ArrayList<>();
    for (UsageSegment segment : segments) {
      EngineUnit unit = units.get(segment.rentalUnitId());
      Map<AllocationMethod, BigDecimal> keyUnits = new EnumMap<>(AllocationMethod.class);
      BigDecimal days = BigDecimal.valueOf(segment.days());
      BigDecimal area = unit.livingArea().multiply(segment.share());
      // Persons live in the apartment: a parking space, garage or storage room of the same lease
      // must not count them again (decision 2026-12-04-settlement-persons-only-on-apartments,
      // T-02).
      BigDecimal persons =
          unit.unitType() == UnitType.APARTMENT
              ? BigDecimal.valueOf(segment.householdSize())
              : BigDecimal.ZERO;

      keyUnits.put(AllocationMethod.NHN, area.multiply(days));
      BigDecimal areaUnits = area.divide(FIFTEEN, 0, RoundingMode.CEILING);
      keyUnits.put(AllocationMethod.MSE, areaUnits.add(persons).multiply(days));
      keyUnits.put(AllocationMethod.PNZ, persons.multiply(days));
      keyUnits.put(
          AllocationMethod.AWE,
          unit.unitType() == UnitType.APARTMENT ? segment.share().multiply(days) : BigDecimal.ZERO);
      if (agtAvailable) {
        keyUnits.put(AllocationMethod.AGT, area.multiply(degreeDays(segment.range())));
      }
      result.add(new SegmentKeyUnits(segment, keyUnits, consumption(segment, assigned)));
    }
    requireAllReadingsAssigned(assigned);
    return result;
  }

  private Map<String, BigDecimal> consumption(UsageSegment segment, Set<ReadingKey> assigned) {
    Map<String, BigDecimal> perKey = new TreeMap<>();
    long id = segment.isVacancy() ? segment.rentalUnitId() : segment.leaseUnitId();
    readings.forEach((key, value) -> {
      if (key.vacancy() == segment.isVacancy() && key.id() == id && assigned.add(key)) {
        perKey.put(key.keyCode(), value);
      }
    });
    return perKey;
  }

  private void requireAllReadingsAssigned(Set<ReadingKey> assigned) {
    readings.forEach((key, value) -> {
      if (!assigned.contains(key) && value.signum() != 0) {
        throw new IllegalArgumentException(
            key.vacancy()
                ? "WVZ value ("
                    + key.keyCode()
                    + ") for vacancy of rental unit "
                    + key.id()
                    + " that was never vacant"
                : "WVZ value ("
                    + key.keyCode()
                    + ") for lease unit "
                    + key.id()
                    + " that has no usage in the period");
      }
    });
  }

  /**
   * Degree days of a range per R-04, using for each calendar year the table valid in that year.
   *
   * @param range a closed range
   * @return the degree days in per mille
   * @throws IllegalArgumentException if no table is valid for one of its years
   */
  BigDecimal degreeDays(DateRange range) {
    return degreeDaysIfAvailable(range)
        .orElseThrow(() -> new IllegalArgumentException("no degree-day table valid for " + range));
  }

  private Optional<BigDecimal> degreeDaysIfAvailable(DateRange range) {
    BigDecimal total = BigDecimal.ZERO;
    for (DateRange yearPart : range.splitByYear()) {
      int year = yearPart.start().getYear();
      Optional<DegreeDayTable> table =
          degreeDayTables.stream()
              .filter(t -> t.validFromYear() <= year)
              .reduce((a, b) -> a.validFromYear() >= b.validFromYear() ? a : b);
      if (table.isEmpty()) {
        return Optional.empty();
      }
      total = total.add(table.get().degreeDays(yearPart));
    }
    return Optional.of(total);
  }
}
