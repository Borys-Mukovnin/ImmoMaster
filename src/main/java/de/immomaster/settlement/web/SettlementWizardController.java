package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.CostItemSummary;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementDeadline;
import de.immomaster.settlement.SettlementDeadlineService;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Settlement wizard (UC-10, figure 6), steps 1–3: choose or create the period (F-40), check the
 * costs and the consumption data. Read-only for management; creating a period is for ADMIN and
 * CLERK.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementWizardController {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  static final Map<SettlementStatus, String> STATUS_LABELS =
      Map.of(
          SettlementStatus.OPEN, "Offen",
          SettlementStatus.CALCULATED, "Berechnet",
          SettlementStatus.RELEASED, "Freigegeben",
          SettlementStatus.CLOSED, "Abgeschlossen");

  private final SettlementService settlements;
  private final SettlementDeadlineService deadlines;
  private final PropertyService properties;
  private final CostService costs;
  private final FuelService fuel;
  private final Co2CostService co2;
  private final Clock clock;

  SettlementWizardController(
      SettlementService settlements,
      SettlementDeadlineService deadlines,
      PropertyService properties,
      CostService costs,
      FuelService fuel,
      Co2CostService co2,
      ObjectProvider<Clock> clock) {
    this.settlements = settlements;
    this.deadlines = deadlines;
    this.properties = properties;
    this.costs = costs;
    this.fuel = fuel;
    this.co2 = co2;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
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
    model.addAttribute("newYear", LocalDate.now(clock).getYear() - 1);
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

  /** Step 2: the cost items of the period with key and sum (UC-10 step 2). */
  @GetMapping("/settlements/{periodId}/costs")
  String costs(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = addWizard(model, periodId, 2);
    List<CostItemSummary> items = costs.costItems(period.propertyId(), period.year());
    model.addAttribute("items", items.stream().map(CostRow::of).toList());
    model.addAttribute(
        "allocatableTotal",
        Money.sum(
                items.stream()
                    .filter(CostItemSummary::allocatable)
                    .map(CostItemSummary::allocationAmount)
                    .toList())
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
    SettlementPeriodSummary period = addWizard(model, periodId, 3);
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

  /** "70", "62,5": a share without trailing zeros. */
  private static String percent(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString().replace('.', ',');
  }

  /**
   * Adds the wizard frame: period, property, step, status and the § 556 deadline hint (figure 6).
   */
  private SettlementPeriodSummary addWizard(Model model, long periodId, int step) {
    SettlementPeriodSummary period =
        settlements
            .findPeriod(periodId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    model.addAttribute("period", period);
    model.addAttribute("step", step);
    model.addAttribute("statusLabel", STATUS_LABELS.get(period.status()));
    model.addAttribute(
        "propertyName",
        properties.findById(period.propertyId()).map(PropertySummary::name).orElse("–"));
    model.addAttribute(
        "deadline",
        deadlines.deadlines(period.propertyId(), LocalDate.now(clock)).stream()
            .filter(d -> d.year() == period.year())
            .findFirst()
            .map(SettlementDeadline::deadline)
            .map(GERMAN_DATE::format)
            .orElse(null));
    return period;
  }

  /** A period in the list of step 1. */
  record PeriodRow(long id, int year, String period, String status, int releaseNumber) {

    static PeriodRow of(SettlementPeriodSummary p) {
      return new PeriodRow(
          p.id(),
          p.year(),
          p.period().start().format(GERMAN_DATE) + " – " + p.period().end().format(GERMAN_DATE),
          STATUS_LABELS.get(p.status()),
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
