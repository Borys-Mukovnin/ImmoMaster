package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.HeatingCostSplit;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * Allocates the costs of one settlement period to the parties and the vacancy (R-06, R-07, R-09)
 * and checks the control totals (R-13). Stateless; one instance per calculation.
 */
final class CostAllocator {

  /**
   * The allocation key of the heat meters (Wärmeverbrauchszähler, reference data). Heating
   * consumption costs are allocated by its readings; other WVZ keys (e.g. water meters) are only
   * used by the cost items that name them.
   */
  static final String HEATING_CONSUMPTION_KEY = "WVZ";

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private final SettlementInput input;
  private final SettlementResult result;
  private final List<Long> leaseIds;
  private final List<CostShareLine> lines = new ArrayList<>();
  private final List<AllocationProblem> problems = new ArrayList<>();

  CostAllocator(SettlementInput input, SettlementResult result) {
    this.input = input;
    this.result = result;
    TreeSet<Long> leases = new TreeSet<>();
    for (UsageSegment segment : result.segments()) {
      if (!segment.isVacancy()) {
        leases.add(segment.leaseId());
      }
    }
    this.leaseIds = List.copyOf(leases);
  }

  CostAllocation allocate() {
    Money heatingItems = Money.ZERO;
    for (CostItemSummary item : input.costItems()) {
      if (item.heating() && item.allocatable()) {
        // Contained in HeatingCostSplit.heatingAncillaryCosts, never allocated on its own (R-07).
        // The sum is only used to check the split. Non-allocatable heating items are borne by the
        // landlord like any other non-allocatable item and are in neither.
        heatingItems = heatingItems.plus(item.allocationAmount());
      } else if (item.allocatable()) {
        allocate(
            CostShareKind.COST_ITEM,
            item.id(),
            item.name(),
            item.allocationMethod(),
            item.allocationKeyCode(),
            item.allocationAmount());
      }
    }
    HeatingCostSplit heating = input.heatingCostSplit();
    if (heating != null && heating.propertyId() != input.propertyId()) {
      problems.add(otherProperty("Die Heizkostenaufteilung"));
      heating = null;
    } else if (heating != null) {
      allocateHeating(heating, heatingItems);
    } else if (!heatingItems.isZero()) {
      problems.add(
          new AllocationProblem(
              AllocationProblem.Type.MISSING_HEATING_SPLIT,
              null,
              null,
              "Es gibt Heizkosten-Positionen, aber keine Heizkostenaufteilung"
                  + " (Brennstoff, Verbrauchsanteil, Grundkostenschlüssel)."));
    }
    Co2CostSplit co2 = input.co2CostSplit();
    Money co2LandlordShare = Money.ZERO;
    if (co2 != null && co2.propertyId() != input.propertyId()) {
      problems.add(otherProperty("Die CO2-Kostenaufteilung"));
    } else if (co2 != null) {
      co2LandlordShare = co2.landlordShare();
      allocateCo2(co2, heating);
    }
    return new CostAllocation(lines, co2LandlordShare, problems);
  }

  private void allocateHeating(HeatingCostSplit heating, Money heatingItems) {
    if (!heatingItems.equals(heating.heatingAncillaryCosts())) {
      problems.add(
          new AllocationProblem(
              AllocationProblem.Type.CONTROL_TOTAL,
              null,
              null,
              "Die Heiznebenkosten der Heizkostenaufteilung ("
                  + heating.heatingAncillaryCosts().rounded().format()
                  + ") stimmen nicht mit der Summe der Heizkosten-Positionen ("
                  + heatingItems.rounded().format()
                  + ") überein."));
    }
    AllocationMethod baseKey = heating.baseCostAllocationKey();
    allocate(
        CostShareKind.HEATING_BASE,
        null,
        "Heizkosten Grundkosten",
        baseKey,
        baseKey.name(),
        heating.baseCosts());
    allocate(
        CostShareKind.HEATING_CONSUMPTION,
        null,
        "Heizkosten Verbrauchskosten",
        AllocationMethod.WVZ,
        HEATING_CONSUMPTION_KEY,
        heating.consumptionCosts());
  }

  /** The tenant share is split like the heating costs: × v by WVZ, the rest by AGT/NHN (R-09). */
  private void allocateCo2(Co2CostSplit co2, HeatingCostSplit heating) {
    Money tenantShare = co2.tenantShare();
    if (heating == null) {
      if (!tenantShare.isZero()) {
        problems.add(
            new AllocationProblem(
                AllocationProblem.Type.MISSING_HEATING_SPLIT,
                null,
                null,
                "Der Mieteranteil der CO2-Kosten kann ohne Heizkostenaufteilung"
                    + " (Verbrauchsanteil, Grundkostenschlüssel) nicht umgelegt werden."));
      }
      return;
    }
    Money consumption = tenantShare.times(heating.heatingConsumptionShare()).dividedBy(HUNDRED);
    AllocationMethod baseKey = heating.baseCostAllocationKey();
    allocate(
        CostShareKind.CO2_BASE,
        null,
        "CO2-Kosten Mieteranteil Grundkosten",
        baseKey,
        baseKey.name(),
        tenantShare.minus(consumption));
    allocate(
        CostShareKind.CO2_CONSUMPTION,
        null,
        "CO2-Kosten Mieteranteil Verbrauchskosten",
        AllocationMethod.WVZ,
        HEATING_CONSUMPTION_KEY,
        consumption);
  }

  private void allocate(
      CostShareKind kind,
      Long costItemId,
      String name,
      AllocationMethod method,
      String keyCode,
      Money amount) {
    BigDecimal totalUnits;
    try {
      totalUnits = result.totalUnits(method, keyCode);
    } catch (IllegalArgumentException e) {
      problems.add(
          new AllocationProblem(
              AllocationProblem.Type.KEY_NOT_AVAILABLE,
              costItemId,
              keyCode,
              "„" + name + "“: " + keyNotAvailable(method, keyCode)));
      return;
    }
    if (totalUnits.signum() == 0) {
      if (!amount.isZero()) {
        problems.add(
            new AllocationProblem(
                AllocationProblem.Type.NO_TOTAL_UNITS,
                costItemId,
                keyCode,
                "„"
                    + name
                    + "“: Der Umlageschlüssel "
                    + keyCode
                    + " hat im Abrechnungszeitraum keine Einheiten (G = 0), der Betrag von "
                    + amount.rounded().format()
                    + " kann nicht umgelegt werden."));
        return;
      }
    }
    List<PartyCostShare> shares = new ArrayList<>();
    for (long leaseId : leaseIds) {
      BigDecimal units = result.unitsOf(leaseId, method, keyCode);
      if (units.signum() != 0) {
        shares.add(new PartyCostShare(leaseId, units, share(amount, units, totalUnits)));
      }
    }
    BigDecimal vacancyUnits = result.vacancyUnits(method, keyCode);
    CostShareLine line =
        new CostShareLine(
            kind,
            costItemId,
            name,
            method,
            keyCode,
            amount,
            totalUnits,
            shares,
            vacancyUnits,
            share(amount, vacancyUnits, totalUnits));
    lines.add(line);
    if (!line.controlTotalsMatch()) {
      problems.add(
          new AllocationProblem(
              AllocationProblem.Type.CONTROL_TOTAL,
              costItemId,
              keyCode,
              "„"
                  + name
                  + "“: Die Kontrollsumme ist nicht erfüllt (Summe der Anteile "
                  + precise(line.sharesTotal())
                  + " statt "
                  + precise(amount)
                  + ")."));
    }
  }

  /** German amount with 4 decimal places, finer than the 0.001 € tolerance (R-13). */
  private static String precise(Money amount) {
    DecimalFormat format =
        new DecimalFormat("#,##0.0000", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    format.setRoundingMode(Money.ROUNDING);
    return format.format(amount.amount()) + " €";
  }

  private static AllocationProblem otherProperty(String what) {
    return new AllocationProblem(
        AllocationProblem.Type.CONTROL_TOTAL,
        null,
        null,
        what + " gehört zu einer anderen Liegenschaft und wird nicht umgelegt.");
  }

  /** Anteil = Umlagebetrag × E / G_k (R-06); 0 € without units. */
  private static Money share(Money amount, BigDecimal units, BigDecimal totalUnits) {
    if (units.signum() == 0 || totalUnits.signum() == 0) {
      return Money.ZERO;
    }
    return amount.times(units).dividedBy(totalUnits);
  }

  private static String keyNotAvailable(AllocationMethod method, String keyCode) {
    return switch (method) {
      case FEST -> "Der Umlageschlüssel " + keyCode + " (fester Betrag) ist noch nicht definiert.";
      case AGT ->
          "Für den Umlageschlüssel "
              + keyCode
              + " fehlt eine Gradtagstabelle für den Abrechnungszeitraum.";
      default ->
          "Die Einheiten des Umlageschlüssels " + keyCode + " können nicht berechnet werden.";
    };
  }
}
