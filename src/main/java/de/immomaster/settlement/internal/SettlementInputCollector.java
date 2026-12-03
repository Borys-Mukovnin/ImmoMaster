package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.CostService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.lease.LeaseDetails;
import de.immomaster.lease.LeaseService;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.settlement.engine.EngineConditionPeriod;
import de.immomaster.settlement.engine.EngineLeaseUnit;
import de.immomaster.settlement.engine.EngineUnit;
import de.immomaster.settlement.engine.SettlementInput;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Collects the input of a settlement period from the other modules' public APIs: rental units
 * (masterdata), leases with lease units and condition periods (lease), cost data (costs). Shared by
 * the pre-check (F-41) and the calculation run (F-42), so both see the same data. Prepayments are
 * not collected yet; the calculation run adds them (F-43).
 */
@Component
class SettlementInputCollector {

  private final RentalUnitService rentalUnits;
  private final LeaseService leases;
  private final FuelService fuel;
  private final Supplier<CostService> costs;

  // costs has no production CostService yet (its parts arrive with #72 and the related issues), so
  // it is looked up when used; until then the pre-check reports that the cost data is unavailable.
  @Autowired
  SettlementInputCollector(
      RentalUnitService rentalUnits,
      LeaseService leases,
      FuelService fuel,
      ObjectProvider<CostService> costs) {
    this(rentalUnits, leases, fuel, () -> costs.getIfAvailable());
  }

  SettlementInputCollector(
      RentalUnitService rentalUnits,
      LeaseService leases,
      FuelService fuel,
      Supplier<CostService> costs) {
    this.rentalUnits = rentalUnits;
    this.leases = leases;
    this.fuel = fuel;
    this.costs = costs;
  }

  /**
   * The collected input of one period, with the names the pre-check shows and the problems found
   * while collecting.
   *
   * @param settlement the engine input (without prepayments)
   * @param year the settlement year of the cost data
   * @param unitCodes rental unit ID → code, e.g. "EG_L"
   * @param leaseNumbers lease ID → lease number
   * @param fuelProblem German message why the fuel costs cannot be determined, or null
   * @param heatingProblem German message why the heating cost split failed, or null
   */
  record CollectedInput(
      SettlementInput settlement,
      int year,
      Map<Long, String> unitCodes,
      Map<Long, String> leaseNumbers,
      String fuelProblem,
      String heatingProblem) {

    CollectedInput {
      unitCodes = Map.copyOf(unitCodes);
      leaseNumbers = Map.copyOf(leaseNumbers);
    }
  }

  /**
   * Collects the input of a property and settlement year.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param period the settlement period, a closed range
   * @return the input
   * @throws BusinessException if the cost data is not available
   */
  CollectedInput collect(long propertyId, int year, DateRange period) {
    CostService costService = costs.get();
    if (costService == null) {
      throw new BusinessException("Die Kostendaten sind noch nicht verfügbar.");
    }
    Map<Long, String> unitCodes = new LinkedHashMap<>();
    List<EngineUnit> units = new ArrayList<>();
    for (RentalUnitSummary unit : rentalUnits.findByProperty(propertyId)) {
      unitCodes.put(unit.id(), unit.code());
      units.add(
          new EngineUnit(
              unit.id(),
              unit.unitType(),
              unit.livingArea() == null ? BigDecimal.ZERO : unit.livingArea(),
              availability(unit)));
    }
    Map<Long, String> leaseNumbers = new LinkedHashMap<>();
    List<EngineLeaseUnit> leaseUnits = new ArrayList<>();
    List<EngineConditionPeriod> conditions = new ArrayList<>();
    for (LeaseDetails details : leases.leaseDetailsOfProperty(propertyId, period)) {
      leaseNumbers.put(details.lease().id(), details.lease().leaseNumber());
      details
          .leaseUnits()
          .forEach(lu ->
              leaseUnits.add(
                  new EngineLeaseUnit(
                      lu.leaseUnitId(), lu.leaseId(), lu.rentalUnitId(), lu.share(), lu.active())));
      details
          .conditionPeriods()
          .forEach(cp ->
              conditions.add(
                  new EngineConditionPeriod(cp.leaseId(), cp.valid(), cp.householdSize())));
    }
    List<DegreeDayTable> tables = new ArrayList<>();
    for (DateRange yearPart : period.splitByYear()) {
      costService
          .degreeDayTable(yearPart.start().getYear())
          .filter(t -> !tables.contains(t))
          .ifPresent(tables::add);
    }
    String fuelProblem = problemOf(() -> fuel.fuelCosts(propertyId, year));
    HeatingCostSplit heating = null;
    String heatingProblem = null;
    try {
      heating = costService.heatingCostSplit(propertyId, year).orElse(null);
    } catch (BusinessException e) {
      heatingProblem = e.getMessage();
    }
    SettlementInput input =
        new SettlementInput(
            propertyId,
            period,
            units,
            leaseUnits,
            conditions,
            costService.costItems(propertyId, year),
            heating,
            costService.co2CostSplit(propertyId, year).orElse(null),
            costService.consumptionReadings(propertyId, year),
            tables,
            List.of());
    return new CollectedInput(input, year, unitCodes, leaseNumbers, fuelProblem, heatingProblem);
  }

  /** Rentable from/until as the unit's availability; null if the unit is never restricted. */
  private static DateRange availability(RentalUnitSummary unit) {
    if (unit.rentableFrom() == null && unit.rentableUntil() == null) {
      return null;
    }
    LocalDate from = unit.rentableFrom() == null ? LocalDate.MIN : unit.rentableFrom();
    return new DateRange(from, unit.rentableUntil());
  }

  private static String problemOf(Supplier<Optional<?>> call) {
    try {
      call.get();
      return null;
    } catch (BusinessException e) {
      return e.getMessage();
    }
  }
}
