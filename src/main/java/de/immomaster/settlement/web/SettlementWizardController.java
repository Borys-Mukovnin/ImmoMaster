package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Settlement wizard (UC-10, figure 6), steps 1–3: choose or create the period (F-40), check the
 * costs and the consumption data. Read-only for management; creating a period is for ADMIN and
 * CLERK.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementWizardController {

  private static final DateTimeFormatter GERMAN_DATE = WizardFrame.GERMAN_DATE;

  private final SettlementService settlements;
  private final WizardFrame frame;
  private final PropertyService properties;
  private final CostService costs;
  private final FuelService fuel;
  private final Co2CostService co2;

  SettlementWizardController(
      SettlementService settlements,
      WizardFrame frame,
      PropertyService properties,
      CostService costs,
      FuelService fuel,
      Co2CostService co2) {
    this.settlements = settlements;
    this.frame = frame;
    this.properties = properties;
    this.costs = costs;
    this.fuel = fuel;
    this.co2 = co2;
  }

  /** Step 1: the periods of a property; without a parameter the first active property. */
  @GetMapping("/settlements")
  String periods(@RequestParam(required = false) Long property, Model model) {
    List<PropertySummary> all = properties.findAll();
    Optional<PropertySummary> selected =
        property != null
            ? all.stream().filter(p -> p.id().equals(property)).findFirst()
            : all.stream().filter(PropertySummary::active).findFirst();
    if (property != null && selected.isEmpty()) {
      model.addAttribute("error", "Die Liegenschaft wurde nicht gefunden.");
    }
    model.addAttribute("properties", all);
    model.addAttribute("property", selected.orElse(null));
    model.addAttribute(
        "periods",
        selected
            .map(p -> settlements.periodsOf(p.id()).stream().map(PeriodRow::of).toList())
            .orElse(List.of()));
    model.addAttribute("newYear", frame.today().getYear() - 1);
    return "settlement/index";
  }

  /** Step 1: creates the period of a year (F-40, calendar year by default). */
  @PostMapping("/settlements")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String create(
      @RequestParam long property,
      @RequestParam(required = false) String year,
      RedirectAttributes redirect) {
    // Text, so that a value that isn't a year gets a German message instead of a bare 400.
    Integer settlementYear =
        year == null || !year.strip().matches("\\d{4}") ? null : Integer.valueOf(year.strip());
    if (settlementYear == null) {
      redirect.addFlashAttribute(
          "error", "Bitte das Abrechnungsjahr als Zahl angeben, z. B. 2025.");
      return "redirect:/settlements?property=" + property;
    }
    long periodId;
    try {
      periodId = settlements.createPeriod(property, settlementYear);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return "redirect:/settlements?property=" + property;
    }
    redirect.addFlashAttribute("success", "Abrechnungsperiode " + settlementYear + " angelegt.");
    return "redirect:/settlements/" + periodId + "/costs";
  }

  /**
   * Step 2: the cost items of the period with key and sum (UC-10 step 2). Heating ancillary items
   * have no key of their own: they are part of the heating costs H = fuel costs + Σ heating
   * ancillary costs, which are split into base and consumption costs (R-07). The total
   * "Umlagefähige Kosten" is what the calculation allocates (T-09): items with their own key + H +
   * the tenants' CO2 share (R-09).
   */
  @GetMapping("/settlements/{periodId}/costs")
  String costs(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 2);
    long propertyId = period.propertyId();
    int year = period.year();
    List<CostItemSummary> items = costs.costItems(propertyId, year);
    List<CostItemSummary> heatingItems =
        items.stream().filter(i -> i.allocatable() && i.heating()).toList();
    model.addAttribute(
        "items",
        items.stream().filter(i -> !(i.allocatable() && i.heating())).map(CostRow::of).toList());
    model.addAttribute("heatingItems", heatingItems.stream().map(CostRow::of).toList());
    Money ownKeyTotal =
        Money.sum(
            items.stream()
                .filter(i -> i.allocatable() && !i.heating())
                .map(CostItemSummary::allocationAmount)
                .toList());
    Money heatingItemsTotal =
        Money.sum(heatingItems.stream().map(CostItemSummary::allocationAmount).toList());
    HeatingCostSplit heating = quietly(() -> costs.heatingCostSplit(propertyId, year));
    Money co2TenantShare =
        Optional.ofNullable(quietly(() -> costs.co2CostSplit(propertyId, year)))
            .map(Co2CostSplit::tenantShare)
            .orElse(Money.ZERO);
    model.addAttribute("heating", heating);
    model.addAttribute("heatingAncillaryTotal", heatingItemsTotal.format());
    if (heating != null) {
      model.addAttribute("consumptionShare", percent(heating.heatingConsumptionShare()));
      model.addAttribute(
          "baseShare",
          percent(BigDecimal.valueOf(100).subtract(heating.heatingConsumptionShare())));
    }
    model.addAttribute("heatingKey", heatingKey(heating));
    model.addAttribute("co2TenantShare", co2TenantShare.isZero() ? null : co2TenantShare.format());
    model.addAttribute(
        "allocatableTotal",
        ownKeyTotal
            .plus(heating == null ? heatingItemsTotal : heating.heatingCosts())
            .plus(co2TenantShare)
            .format());
    model.addAttribute(
        "otherTotal",
        Money.sum(
                items.stream()
                    .filter(i -> !i.allocatable())
                    .map(CostItemSummary::allocationAmount)
                    .toList())
            .format());
    return "settlement/costs";
  }

  /** Step 3: WVZ values, fuel, CO2 costs and the heating split (UC-10 step 3). */
  @GetMapping("/settlements/{periodId}/consumption")
  String consumption(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 3);
    long propertyId = period.propertyId();
    int year = period.year();
    Map<String, ReadingRow> readings = new TreeMap<>();
    costs
        .consumptionReadings(propertyId, year)
        .forEach(r ->
            readings.merge(
                r.allocationKeyCode(),
                new ReadingRow(r.allocationKeyCode(), 1, r.value()),
                ReadingRow::plus));
    model.addAttribute("readings", List.copyOf(readings.values()));
    model.addAttribute("fuel", fuel.fuelCosts(propertyId, year).orElse(null));
    model.addAttribute("co2", co2.find(propertyId, year).orElse(null));
    HeatingCostSplit heating = costs.heatingCostSplit(propertyId, year).orElse(null);
    model.addAttribute("heating", heating);
    if (heating != null) {
      model.addAttribute("consumptionShare", percent(heating.heatingConsumptionShare()));
      model.addAttribute(
          "baseShare",
          percent(BigDecimal.valueOf(100).subtract(heating.heatingConsumptionShare())));
    }
    return "settlement/consumption";
  }

  /** "über Heizkosten (AGT/WVZ)": how heating ancillary items are allocated (R-07). */
  private static String heatingKey(HeatingCostSplit heating) {
    return heating == null
        ? "über Heizkosten"
        : "über Heizkosten (" + heating.baseCostAllocationKey().name() + "/WVZ)";
  }

  /**
   * The heating or CO2 split, or null if it is not recorded or cannot be calculated yet. Step 2
   * only shows the costs; the pre-check (F-41) reports why a split is missing. Catches the same
   * exceptions as the input collection of the calculation (the splits validate their input with
   * {@link IllegalArgumentException}).
   */
  private static <T> T quietly(Supplier<Optional<T>> split) {
    try {
      return split.get().orElse(null);
    } catch (BusinessException | IllegalArgumentException e) {
      return null;
    }
  }

  /** "70", "62,5": a share without trailing zeros. */
  private static String percent(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /** A period in the list of step 1. */
  record PeriodRow(long id, int year, String period, String status, int releaseNumber) {

    static PeriodRow of(SettlementPeriodSummary p) {
      return new PeriodRow(
          p.id(),
          p.year(),
          p.period().start().format(GERMAN_DATE) + " – " + p.period().end().format(GERMAN_DATE),
          WizardFrame.STATUS_LABELS.get(p.status()),
          p.releaseNumber());
    }
  }

  /** A cost item in step 2. */
  record CostRow(
      String costType,
      String name,
      String key,
      int invoices,
      String amount,
      String factor,
      String allocationAmount,
      boolean allocatable) {

    /** The invoice sum, the factor and the allocation amount (R-06) that step 4 allocates. */
    static CostRow of(CostItemSummary i) {
      return new CostRow(
          i.costTypeName() == null ? "–" : i.costTypeName(),
          i.name(),
          i.allocationKeyCode() + " – " + i.allocationKeyName(),
          i.invoiceCount(),
          i.amount().format(),
          percent(i.allocationFactor()),
          i.allocationAmount().format(),
          i.allocatable());
    }
  }

  /** The values recorded for one WVZ key in step 3. */
  record ReadingRow(String key, int count, BigDecimal total) {

    ReadingRow plus(ReadingRow other) {
      return new ReadingRow(key, count + other.count, total.add(other.total));
    }
  }
}
