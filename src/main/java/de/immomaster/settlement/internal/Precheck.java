package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingSummary;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.settlement.PrecheckCheck;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.engine.SettlementEngine;
import de.immomaster.settlement.engine.SettlementInput;
import de.immomaster.settlement.engine.SettlementResult;
import de.immomaster.settlement.engine.UsageSegment;
import de.immomaster.settlement.internal.SettlementInputCollector.CollectedInput;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The checklist of the pre-check (F-41): pure logic on the collected input, no database. Every
 * check yields one OK item or one item per problem, so the user sees all problems at once (UC-10
 * 4a). Messages are German, keys are stable ({@code CHECK:subject}) so warnings can be confirmed.
 *
 * <p>Follows docs/decisions/2026-12-03-settlement-cost-allocation.md: heating and CO2 consumption
 * parts use the key {@code WVZ}, non-allocatable cost items are borne by the landlord and not
 * checked, the FEST method blocks until the spec defines it.
 */
final class Precheck {

  /** Key of the heat meter readings for the heating consumption costs (R-07). */
  static final String HEATING_CONSUMPTION_KEY = "WVZ";

  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private final SettlementEngine engine = new SettlementEngine();

  /**
   * The pre-check of a period, evaluated on input that was already collected. The calculation run
   * uses it so it collects the input only once (NF-22).
   */
  PrecheckResult result(SettlementPeriod period, CollectedInput input) {
    return new PrecheckResult(
        period.getPropertyId(),
        period.getYear(),
        period.getPeriod(),
        check(input),
        period.getPrecheckConfirmedWarnings());
  }

  /**
   * Returns the result if the period can be calculated (F-41).
   *
   * @throws BusinessException with a German message if it has errors or unconfirmed warnings
   */
  PrecheckResult requireNoBlockers(PrecheckResult result) {
    int errors = result.errors().size();
    if (errors > 0) {
      throw new BusinessException(
          errors == 1
              ? "Die Vorprüfung hat einen Fehler. Bitte erst die Daten korrigieren."
              : "Die Vorprüfung hat " + errors + " Fehler. Bitte erst die Daten korrigieren.");
    }
    List<PrecheckItem> open = result.unconfirmedWarnings();
    if (!open.isEmpty()) {
      throw new BusinessException(
          open.size() == 1
              ? "Eine Warnung der Vorprüfung ist noch nicht bestätigt."
              : open.size() + " Warnungen der Vorprüfung sind noch nicht bestätigt.");
    }
    return result;
  }

  /**
   * Runs all checks.
   *
   * @param in the collected input of the period
   * @return the items ordered by {@link PrecheckCheck}
   */
  List<PrecheckItem> check(CollectedInput in) {
    Links links = new Links(in.settlement().propertyId(), in.year());
    Items items = new Items();
    SettlementInput input = in.settlement();
    List<CostItemSummary> allocated =
        input.costItems().stream().filter(CostItemSummary::allocatable).toList();
    List<CostItemSummary> ownKey = allocated.stream().filter(i -> !i.heating()).toList();

    checkAllocationKeys(ownKey, items, links);
    checkInvoices(allocated, items, links);
    List<UsageSegment> segments = checkUsageData(in, items, links);
    if (segments != null) {
      checkConsumptionReadings(in, ownKey, segments, items, links);
    }
    checkFuelStock(in, items, links);
    checkHeatingCosts(in, allocated, items, links);
    boolean degreeDaysComplete = checkDegreeDays(input, items);
    if (segments != null) {
      checkTotalUnits(in, ownKey, segments, degreeDaysComplete, items, links);
    }
    return items.ordered();
  }

  private static void checkAllocationKeys(List<CostItemSummary> ownKey, Items items, Links links) {
    for (CostItemSummary item : ownKey) {
      if (item.allocationMethod() == AllocationMethod.FEST) {
        items.error(
            PrecheckCheck.ALLOCATION_KEYS,
            "Die Kostenposition „"
                + item.name()
                + "“ nutzt den Umlageschlüssel "
                + item.allocationKeyCode()
                + " (fester Betrag), der noch nicht berechnet werden kann. Bitte einen anderen"
                + " Schlüssel wählen.",
            links.costItem(item.id()),
            "ALLOCATION_KEYS:" + item.id());
      }
    }
    items.okIfNone(
        PrecheckCheck.ALLOCATION_KEYS,
        "Alle Kostenpositionen haben einen gültigen Umlageschlüssel.");
  }

  private static void checkInvoices(List<CostItemSummary> allocated, Items items, Links links) {
    for (CostItemSummary item : allocated) {
      if (item.invoiceCount() == 0) {
        items.warning(
            PrecheckCheck.INVOICES,
            "Die Kostenposition „"
                + item.name()
                + "“ hat keine Belege und wird mit 0,00 € abgerechnet. Bitte bestätigen.",
            links.costItem(item.id()),
            "INVOICES:none:" + item.id());
      } else if (item.amount().isZero()) {
        items.warning(
            PrecheckCheck.INVOICES,
            "Die Belege der Kostenposition „" + item.name() + "“ ergeben 0,00 €. Bitte bestätigen.",
            links.costItem(item.id()),
            "INVOICES:zero:" + item.id());
      }
    }
    items.okIfNone(PrecheckCheck.INVOICES, "Zu allen Kostenpositionen liegen Belege vor.");
  }

  /** Returns the usage segments, or null if the lease data is inconsistent (then reported). */
  private List<UsageSegment> checkUsageData(CollectedInput in, Items items, Links links) {
    try {
      List<UsageSegment> segments = engine.usageSegments(in.settlement());
      items.ok(PrecheckCheck.USAGE_DATA, "Die Belegung der Mieteinheiten ist vollständig.");
      return segments;
    } catch (IllegalArgumentException e) {
      items.error(
          PrecheckCheck.USAGE_DATA,
          "Die Belegung ist unvollständig oder widersprüchlich, z. B. fehlt einem Mietvertrag für"
              + " einige Tage die Konditionsperiode. Verbrauchswerte und Gesamteinheiten können erst"
              + " danach geprüft werden.",
          links.leases(),
          "USAGE_DATA");
      return null;
    }
  }

  /**
   * WVZ values for every user of a unit with living area: each lease unit with usage and each unit
   * with vacancy (F-41). Units without living area need no heat meter value (key {@code WVZ}); a
   * recorded value is still used.
   */
  private static void checkConsumptionReadings(
      CollectedInput in,
      List<CostItemSummary> ownKey,
      List<UsageSegment> segments,
      Items items,
      Links links) {
    Set<String> keys = new LinkedHashSet<>();
    if (in.settlement().heatingCostSplit() != null || !co2TenantShare(in).isZero()) {
      keys.add(HEATING_CONSUMPTION_KEY);
    }
    ownKey.stream()
        .filter(i -> i.allocationMethod() == AllocationMethod.WVZ)
        .forEach(i -> keys.add(i.allocationKeyCode()));

    Map<String, UsageSegment> users = users(segments);
    Set<String> recorded = new LinkedHashSet<>();
    for (ConsumptionReadingSummary reading : in.settlement().consumptionReadings()) {
      recorded.add(reading.allocationKeyCode() + ":" + userKey(reading));
    }
    Set<Long> unheated = unitsWithoutLivingArea(in.settlement());
    for (String key : keys) {
      for (Map.Entry<String, UsageSegment> user : users.entrySet()) {
        // Units without living area are not heated and have no heat meter: a missing heat meter
        // value counts as 0 (R-03 "sonst 0", decision
        // 2026-12-09-settlement-wvz-only-for-living-area). Other WVZ keys (e.g. a water meter on a
        // garage) still need a value.
        boolean exempt =
            key.equals(HEATING_CONSUMPTION_KEY)
                && unheated.contains(user.getValue().rentalUnitId());
        if (!exempt && !recorded.contains(key + ":" + user.getKey())) {
          items.error(
              PrecheckCheck.CONSUMPTION_READINGS,
              "Für " + describe(in, user.getValue()) + " fehlt der Verbrauchswert (" + key + ").",
              links.heating(),
              "CONSUMPTION_READINGS:" + key + ":" + user.getKey());
        }
      }
    }
    for (ConsumptionReadingSummary reading : in.settlement().consumptionReadings()) {
      if (!users.containsKey(userKey(reading)) && reading.value().signum() != 0) {
        String unit = in.unitCodes().getOrDefault(reading.rentalUnitId(), "?");
        items.error(
            PrecheckCheck.CONSUMPTION_READINGS,
            reading.isVacancy()
                ? "Für den Leerstand der Einheit "
                    + unit
                    + " ist ein Verbrauchswert ("
                    + reading.allocationKeyCode()
                    + ") erfasst, die Einheit stand im Zeitraum aber nicht leer."
                : "Für die Einheit "
                    + unit
                    + " ist ein Verbrauchswert ("
                    + reading.allocationKeyCode()
                    + ") zu einer Vertragsposition erfasst, die im Zeitraum nicht genutzt wurde.",
            links.heating(),
            "CONSUMPTION_READINGS:reading:" + reading.id());
      }
    }
    items.okIfNone(
        PrecheckCheck.CONSUMPTION_READINGS,
        keys.isEmpty()
            ? "Es werden keine Verbrauchswerte benötigt."
            : "Für alle Nutzer liegen Verbrauchswerte vor.");
  }

  private static Set<Long> unitsWithoutLivingArea(SettlementInput input) {
    Set<Long> result = new LinkedHashSet<>();
    input.units().stream()
        .filter(u -> u.livingArea().signum() == 0)
        .forEach(u -> result.add(u.rentalUnitId()));
    return result;
  }

  /** The users of the period: first segment per lease unit, first vacancy segment per unit. */
  private static Map<String, UsageSegment> users(List<UsageSegment> segments) {
    Map<String, UsageSegment> users = new LinkedHashMap<>();
    for (UsageSegment segment : segments) {
      String key =
          segment.isVacancy()
              ? "vacancy:" + segment.rentalUnitId()
              : "leaseUnit:" + segment.leaseUnitId();
      users.putIfAbsent(key, segment);
    }
    return users;
  }

  private static String userKey(ConsumptionReadingSummary reading) {
    return reading.isVacancy()
        ? "vacancy:" + reading.rentalUnitId()
        : "leaseUnit:" + reading.leaseUnitId();
  }

  private static String describe(CollectedInput in, UsageSegment segment) {
    String unit = in.unitCodes().getOrDefault(segment.rentalUnitId(), "?");
    if (segment.isVacancy()) {
      return "den Leerstand der Einheit " + unit;
    }
    return "die Einheit "
        + unit
        + " (Vertrag "
        + in.leaseNumbers().getOrDefault(segment.leaseId(), "?")
        + ")";
  }

  private static void checkFuelStock(CollectedInput in, Items items, Links links) {
    if (in.fuelProblem() != null) {
      items.error(PrecheckCheck.FUEL_STOCK, in.fuelProblem(), links.heating(), "FUEL_STOCK");
    } else if (in.fuelRecorded()) {
      items.ok(PrecheckCheck.FUEL_STOCK, "Der Brennstoffbestand zum Stichtag ist erfasst.");
    } else {
      items.ok(
          PrecheckCheck.FUEL_STOCK, "Für die Liegenschaft sind keine Brennstoffdaten erfasst.");
    }
  }

  private static void checkHeatingCosts(
      CollectedInput in, List<CostItemSummary> allocated, Items items, Links links) {
    if (in.heatingProblem() != null) {
      items.error(
          PrecheckCheck.HEATING_COSTS, in.heatingProblem(), links.heating(), "HEATING_COSTS");
    } else if (in.settlement().heatingCostSplit() == null) {
      Money heatingItems =
          Money.sum(
              allocated.stream()
                  .filter(CostItemSummary::heating)
                  .map(CostItemSummary::allocationAmount)
                  .toList());
      if (!heatingItems.isZero()) {
        items.error(
            PrecheckCheck.HEATING_COSTS,
            "Es gibt Heizkostenpositionen über "
                + heatingItems.rounded().format()
                + ", aber keine Aufteilung der Heizkosten. Bitte die Heizkosten erfassen.",
            links.heating(),
            "HEATING_COSTS");
      }
    }
    if (in.co2Problem() != null) {
      items.error(
          PrecheckCheck.HEATING_COSTS, in.co2Problem(), links.heating(), "HEATING_COSTS:co2");
    } else if (in.settlement().heatingCostSplit() == null
        && in.heatingProblem() == null
        && !co2TenantShare(in).isZero()) {
      items.error(
          PrecheckCheck.HEATING_COSTS,
          "Es gibt CO2-Kosten für die Mieter über "
              + co2TenantShare(in).rounded().format()
              + ", aber keine Aufteilung der Heizkosten. Bitte die Heizkosten erfassen.",
          links.heating(),
          "HEATING_COSTS:co2");
    }
    items.okIfNone(PrecheckCheck.HEATING_COSTS, "Die Heizkosten können aufgeteilt werden.");
  }

  /** Returns whether a table is valid for every year of the period. */
  private static boolean checkDegreeDays(SettlementInput input, Items items) {
    boolean complete = true;
    for (DateRange yearPart : input.period().splitByYear()) {
      int year = yearPart.start().getYear();
      boolean found =
          input.degreeDayTables().stream()
              .map(DegreeDayTable::validFromYear)
              .anyMatch(y -> y <= year);
      if (!found) {
        complete = false;
        items.error(
            PrecheckCheck.DEGREE_DAYS,
            "Für das Jahr " + year + " ist keine Gradtagtabelle hinterlegt.",
            "/costs/degree-days",
            "DEGREE_DAYS:" + year);
      }
    }
    items.okIfNone(PrecheckCheck.DEGREE_DAYS, "Die Gradtagtabelle ist vollständig.");
    return complete;
  }

  /** R-06: a key with total units 0 cannot allocate an amount other than 0. */
  private void checkTotalUnits(
      CollectedInput in,
      List<CostItemSummary> ownKey,
      List<UsageSegment> segments,
      boolean degreeDaysComplete,
      Items items,
      Links links) {
    SettlementResult result = engine.calculate(withMatchingReadings(in.settlement(), segments));
    for (CostItemSummary item : ownKey) {
      AllocationMethod method = item.allocationMethod();
      if (item.allocationAmount().isZero()
          || method == AllocationMethod.FEST
          || (method == AllocationMethod.AGT && !degreeDaysComplete)) {
        continue; // nothing to allocate, or already reported as error
      }
      if (result.totalUnits(method, item.allocationKeyCode()).signum() == 0) {
        items.error(
            PrecheckCheck.TOTAL_UNITS,
            zeroUnits(
                item.allocationKeyCode(),
                "die Kostenposition „" + item.name() + "“",
                item.allocationAmount()),
            links.costItem(item.id()),
            "TOTAL_UNITS:" + item.id());
      }
    }
    HeatingCostSplit heating = in.settlement().heatingCostSplit();
    if (heating != null) {
      // the CO2 tenant share is split like the heating costs, with the same keys (R-09)
      Money co2 = co2TenantShare(in);
      Money co2Consumption = co2.times(heating.heatingConsumptionShare()).dividedBy(HUNDRED);
      Money base = heating.baseCosts().plus(co2.minus(co2Consumption));
      Money consumption = heating.consumptionCosts().plus(co2Consumption);
      AllocationMethod baseKey = heating.baseCostAllocationKey();
      if (!base.isZero()
          && (baseKey != AllocationMethod.AGT || degreeDaysComplete)
          && result.totalUnits(baseKey, null).signum() == 0) {
        items.error(
            PrecheckCheck.TOTAL_UNITS,
            zeroUnits(baseKey.name(), "die Grundkosten der Heizung", base),
            links.heating(),
            "TOTAL_UNITS:heating-base");
      }
      if (!consumption.isZero()
          && result.totalUnits(AllocationMethod.WVZ, HEATING_CONSUMPTION_KEY).signum() == 0) {
        items.error(
            PrecheckCheck.TOTAL_UNITS,
            zeroUnits(HEATING_CONSUMPTION_KEY, "die Verbrauchskosten der Heizung", consumption),
            links.heating(),
            "TOTAL_UNITS:heating-consumption");
      }
    }
    items.okIfNone(
        PrecheckCheck.TOTAL_UNITS, "Alle Schlüssel mit Kosten haben Gesamteinheiten über 0.");
  }

  private static Money co2TenantShare(CollectedInput in) {
    Co2CostSplit co2 = in.settlement().co2CostSplit();
    return co2 == null ? Money.ZERO : co2.tenantShare();
  }

  private static String zeroUnits(String keyCode, String what, Money amount) {
    return "Die Gesamteinheiten des Schlüssels "
        + keyCode
        + " sind 0, aber "
        + what
        + " soll "
        + amount.rounded().format()
        + " verteilen.";
  }

  /**
   * Readings without a matching user are reported by the readings check; leave them out so the
   * engine, which rejects them, can still calculate the total units.
   */
  private static SettlementInput withMatchingReadings(
      SettlementInput input, List<UsageSegment> segments) {
    Map<String, UsageSegment> users = users(segments);
    return new SettlementInput(
        input.propertyId(),
        input.period(),
        input.units(),
        input.leaseUnits(),
        input.conditionPeriods(),
        input.costItems(),
        input.heatingCostSplit(),
        input.co2CostSplit(),
        input.consumptionReadings().stream().filter(r -> users.containsKey(userKey(r))).toList(),
        input.degreeDayTables(),
        input.prepayments());
  }

  /** Correction pages (UC-10 4a). */
  private record Links(long propertyId, int year) {
    String costItem(long costItemId) {
      return "/costs/items/" + costItemId;
    }

    String heating() {
      return "/costs/heating?propertyId=" + propertyId + "&year=" + year;
    }

    /** The occupancy overview of the property, which links to the leases. */
    String leases() {
      return "/properties/" + propertyId + "/occupancy";
    }
  }

  /** Collects items per check. */
  private static final class Items {
    private final Map<PrecheckCheck, List<PrecheckItem>> byCheck = new LinkedHashMap<>();

    void ok(PrecheckCheck check, String message) {
      add(new PrecheckItem(check, PrecheckStatus.OK, message, null, check.name()));
    }

    void okIfNone(PrecheckCheck check, String message) {
      if (!byCheck.containsKey(check)) {
        ok(check, message);
      }
    }

    void warning(PrecheckCheck check, String message, String link, String key) {
      add(new PrecheckItem(check, PrecheckStatus.WARNING, message, link, key));
    }

    void error(PrecheckCheck check, String message, String link, String key) {
      add(new PrecheckItem(check, PrecheckStatus.ERROR, message, link, key));
    }

    private void add(PrecheckItem item) {
      byCheck.computeIfAbsent(item.check(), c -> new ArrayList<>()).add(item);
    }

    List<PrecheckItem> ordered() {
      List<PrecheckItem> result = new ArrayList<>();
      for (PrecheckCheck check : PrecheckCheck.values()) {
        result.addAll(byCheck.getOrDefault(check, List.of()));
      }
      return result;
    }
  }
}
