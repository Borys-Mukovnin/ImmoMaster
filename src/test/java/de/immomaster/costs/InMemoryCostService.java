package de.immomaster.costs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Test fixture for modules that consume {@link CostService}, mainly the settlement engine: fill it
 * with the cost data of a scenario (e.g. the 2025 reference data) and pass it to the code under
 * test. Not thread-safe; one instance per test.
 */
public final class InMemoryCostService implements CostService {

  private final List<CostItemSummary> costItems = new ArrayList<>();
  private final Map<String, HeatingCostSplit> heating = new HashMap<>();
  private final Map<String, Co2CostSplit> co2 = new HashMap<>();
  private final List<ConsumptionReadingSummary> readings = new ArrayList<>();
  private final TreeMap<Integer, DegreeDayTable> degreeDays = new TreeMap<>();

  /**
   * Adds cost items.
   *
   * @param items the items
   * @return this fixture
   */
  public InMemoryCostService withCostItems(CostItemSummary... items) {
    costItems.addAll(List.of(items));
    return this;
  }

  /**
   * Sets the heating cost split of its property and year.
   *
   * @param split the split
   * @return this fixture
   */
  public InMemoryCostService withHeatingCostSplit(HeatingCostSplit split) {
    heating.put(key(split.propertyId(), split.year()), split);
    return this;
  }

  /**
   * Sets the CO2 cost split of its property and year.
   *
   * @param split the split
   * @return this fixture
   */
  public InMemoryCostService withCo2CostSplit(Co2CostSplit split) {
    co2.put(key(split.propertyId(), split.year()), split);
    return this;
  }

  /**
   * Adds consumption readings.
   *
   * @param values the readings
   * @return this fixture
   */
  public InMemoryCostService withConsumptionReadings(ConsumptionReadingSummary... values) {
    readings.addAll(List.of(values));
    return this;
  }

  /**
   * Adds a degree-day table.
   *
   * @param table the table
   * @return this fixture
   */
  public InMemoryCostService withDegreeDayTable(DegreeDayTable table) {
    degreeDays.put(table.validFromYear(), table);
    return this;
  }

  @Override
  public List<CostItemSummary> costItems(long propertyId, int year) {
    return costItems.stream()
        .filter(item -> item.propertyId() == propertyId && item.year() == year)
        .sorted(
            Comparator.comparing(
                    CostItemSummary::betrkvNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(CostItemSummary::name))
        .toList();
  }

  @Override
  public Optional<HeatingCostSplit> heatingCostSplit(long propertyId, int year) {
    return Optional.ofNullable(heating.get(key(propertyId, year)));
  }

  @Override
  public Optional<Co2CostSplit> co2CostSplit(long propertyId, int year) {
    return Optional.ofNullable(co2.get(key(propertyId, year)));
  }

  @Override
  public List<ConsumptionReadingSummary> consumptionReadings(long propertyId, int year) {
    return readings.stream()
        .filter(reading -> reading.propertyId() == propertyId && reading.year() == year)
        .toList();
  }

  @Override
  public Optional<DegreeDayTable> degreeDayTable(int year) {
    return Optional.ofNullable(degreeDays.floorEntry(year)).map(Map.Entry::getValue);
  }

  private static String key(long propertyId, int year) {
    return propertyId + "/" + year;
  }
}
