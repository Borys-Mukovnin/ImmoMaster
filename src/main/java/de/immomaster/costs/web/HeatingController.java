package de.immomaster.costs.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.Co2CostService;
import de.immomaster.costs.Co2CostSplit;
import de.immomaster.costs.ConsumptionReadingData;
import de.immomaster.costs.ConsumptionReadingService;
import de.immomaster.costs.ConsumptionSlot;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelEntryService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.FuelStockReadingDetails;
import de.immomaster.costs.internal.Co2TierQuery;
import de.immomaster.costs.internal.CostItemPageOptions;
import de.immomaster.costs.web.HeatingForms.Co2Form;
import de.immomaster.costs.web.HeatingForms.ConsumptionForm;
import de.immomaster.costs.web.HeatingForms.DeliveryForm;
import de.immomaster.costs.web.HeatingForms.ReadingForm;
import de.immomaster.costs.web.HeatingView.Co2View;
import de.immomaster.costs.web.HeatingView.DeliveryRow;
import de.immomaster.costs.web.HeatingView.ReadingRow;
import de.immomaster.costs.web.HeatingView.UserRow;
import de.immomaster.masterdata.PropertySummary;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Page "Heizung &amp; Verbrauch" of a property and year: fuel (F-33), heating costs (F-34), CO2
 * costs (F-35) and consumption values (F-36). Everyone logged in may read; ADMIN and CLERK may
 * change (3.3.1). The services enforce the same rule and reject changes in released periods
 * (BR-08).
 */
@Controller
class HeatingController {

  static final String VIEW = "costs/heating";
  private static final Logger LOG = LoggerFactory.getLogger(HeatingController.class);
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;
  private static final String CHECK_INPUT = "Bitte die markierten Eingaben prüfen.";
  private static final String DELIVERY_FORM = "deliveryForm";
  private static final String READING_FORM = "readingForm";
  private static final String CO2_FORM = "co2Form";
  private static final String CONSUMPTION_FORM = "consumptionForm";
  private static final String EDITING_DELIVERY = "editingDeliveryId";
  private static final String EDITING_READING = "editingReadingId";

  private final FuelService fuel;
  private final FuelEntryService fuelEntries;
  private final CostService costs;
  private final Co2CostService co2Costs;
  private final Co2TierQuery co2Tiers;
  private final ConsumptionReadingService consumption;
  private final CostItemPageOptions options;
  private final Clock clock;

  HeatingController(
      FuelService fuel,
      FuelEntryService fuelEntries,
      CostService costs,
      Co2CostService co2Costs,
      Co2TierQuery co2Tiers,
      ConsumptionReadingService consumption,
      CostItemPageOptions options,
      ObjectProvider<Clock> clock) {
    this.fuel = fuel;
    this.fuelEntries = fuelEntries;
    this.costs = costs;
    this.co2Costs = co2Costs;
    this.co2Tiers = co2Tiers;
    this.consumption = consumption;
    this.options = options;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  /**
   * Shows a property and year (default: the first property, this year). With {@code delivery} or
   * {@code reading} the form is filled to edit that entry.
   */
  @GetMapping("/costs/heating")
  String show(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) Integer year,
      @RequestParam(required = false) Long delivery,
      @RequestParam(required = false) Long reading,
      Model model) {
    List<PropertySummary> properties = options.properties();
    Optional<PropertySummary> selected =
        properties.stream()
            .filter(p -> propertyId == null || p.id().equals(propertyId))
            .findFirst();
    if (propertyId != null && selected.isEmpty()) {
      model.addAttribute("error", "Die Liegenschaft wurde nicht gefunden.");
    }
    int selectedYear = year == null ? LocalDate.now(clock).getYear() : year;
    if (selectedYear < MIN_YEAR || selectedYear > MAX_YEAR) {
      model.addAttribute("error", "Das Abrechnungsjahr muss zwischen 2000 und 2100 liegen.");
      selectedYear = LocalDate.now(clock).getYear();
    }
    if (selected.isPresent()) {
      long id = selected.get().id();
      if (delivery != null) {
        fuelEntries.deliveries(id, selectedYear).stream()
            .filter(d -> d.id() == delivery)
            .findFirst()
            .ifPresentOrElse(
                d -> {
                  model.addAttribute(DELIVERY_FORM, DeliveryForm.of(d));
                  model.addAttribute(EDITING_DELIVERY, d.id());
                },
                () -> model.addAttribute("error", "Die Lieferung wurde nicht gefunden."));
      }
      if (reading != null) {
        fuelEntries.stockReadings(id, selectedYear).stream()
            .filter(r -> r.id() == reading)
            .findFirst()
            .ifPresentOrElse(
                r -> {
                  model.addAttribute(READING_FORM, ReadingForm.of(r));
                  model.addAttribute(EDITING_READING, r.id());
                },
                () -> model.addAttribute("error", "Die Ablesung wurde nicht gefunden."));
      }
    }
    return render(model, properties, selected.orElse(null), selectedYear);
  }

  // ---- fuel (F-33) ----

  /** Adds a delivery, or corrects the one with {@code id}. */
  @PostMapping({"/costs/heating/deliveries", "/costs/heating/deliveries/{id}"})
  @PreAuthorize(EDIT_ROLES)
  String saveDelivery(
      @PathVariable(required = false) Long id,
      @RequestParam long propertyId,
      @RequestParam int year,
      @ModelAttribute(DELIVERY_FORM) DeliveryForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    model.addAttribute(EDITING_DELIVERY, id);
    Target target = new Target(propertyId, year, "#delivery-form");
    DeliveryForm.Data data = form.toData(binding);
    if (data == null || (id != null && form.getVersion() == null)) {
      return failed(model, target, CHECK_INPUT);
    }
    return save(
        model,
        redirect,
        target,
        () -> {
          if (id == null) {
            fuelEntries.addDelivery(
                propertyId,
                data.deliveryDate(),
                data.supplier(),
                data.quantity(),
                data.unit(),
                data.amount());
          } else {
            fuelEntries.updateDelivery(
                propertyId,
                id,
                data.deliveryDate(),
                data.supplier(),
                data.quantity(),
                data.unit(),
                data.amount(),
                form.getVersion());
          }
        },
        "Lieferung gespeichert.",
        data.deliveryDate().getYear());
  }

  /** Deletes a delivery. */
  @PostMapping("/costs/heating/deliveries/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String deleteDelivery(
      @PathVariable long id,
      @RequestParam long propertyId,
      @RequestParam int year,
      @RequestParam long version,
      Model model,
      RedirectAttributes redirect) {
    return save(
        model,
        redirect,
        new Target(propertyId, year, "#fuel"),
        () -> fuelEntries.deleteDelivery(propertyId, id, version),
        "Lieferung gelöscht.",
        year);
  }

  /** Adds a stock reading, or corrects the one with {@code id}. */
  @PostMapping({"/costs/heating/readings", "/costs/heating/readings/{id}"})
  @PreAuthorize(EDIT_ROLES)
  String saveReading(
      @PathVariable(required = false) Long id,
      @RequestParam long propertyId,
      @RequestParam int year,
      @ModelAttribute(READING_FORM) ReadingForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    model.addAttribute(EDITING_READING, id);
    Target target = new Target(propertyId, year, "#reading-form");
    ReadingForm.Data data = form.toData(binding);
    if (data == null || (id != null && form.getVersion() == null)) {
      return failed(model, target, CHECK_INPUT);
    }
    return save(
        model,
        redirect,
        target,
        () -> {
          if (id == null) {
            fuelEntries.addStockReading(
                propertyId,
                data.readingDate(),
                data.quantity(),
                data.capacity(),
                data.determinationMethod(),
                data.value());
          } else {
            fuelEntries.updateStockReading(
                propertyId,
                id,
                data.quantity(),
                data.capacity(),
                data.determinationMethod(),
                data.value(),
                form.getVersion());
          }
        },
        "Bestandsablesung gespeichert.",
        yearOf(data.readingDate(), year));
  }

  /** Deletes a stock reading. */
  @PostMapping("/costs/heating/readings/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String deleteReading(
      @PathVariable long id,
      @RequestParam long propertyId,
      @RequestParam int year,
      @RequestParam long version,
      Model model,
      RedirectAttributes redirect) {
    return save(
        model,
        redirect,
        new Target(propertyId, year, "#fuel"),
        () -> fuelEntries.deleteStockReading(propertyId, id, version),
        "Bestandsablesung gelöscht.",
        year);
  }

  // ---- CO2 costs (F-35) ----

  /** Saves amount and emissions of the year. */
  @PostMapping("/costs/heating/co2")
  @PreAuthorize(EDIT_ROLES)
  String saveCo2(
      @RequestParam long propertyId,
      @RequestParam int year,
      @ModelAttribute(CO2_FORM) Co2Form form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Target target = new Target(propertyId, year, "#co2");
    Co2Form.Data data = form.toData(binding);
    if (data == null) {
      return failed(model, target, CHECK_INPUT);
    }
    if (form.getVersion() == null && co2Costs.find(propertyId, year).isPresent()) {
      model.addAttribute("reload", target.url()); // someone else was first; the service says so
    }
    return save(
        model,
        redirect,
        target,
        () ->
            co2Costs.record(propertyId, year, data.amount(), data.emissionsKg(), form.getVersion()),
        "CO2-Kosten gespeichert.",
        year);
  }

  // ---- consumption values (F-36) ----

  /** Saves all changed consumption values of the year at once. */
  @PostMapping("/costs/heating/consumption")
  @PreAuthorize(EDIT_ROLES)
  String saveConsumption(
      @RequestParam long propertyId,
      @RequestParam int year,
      @ModelAttribute(CONSUMPTION_FORM) ConsumptionForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Target target = new Target(propertyId, year, "#consumption");
    List<ConsumptionReadingData> changes = form.changes(binding);
    if (changes == null) {
      return failed(model, target, CHECK_INPUT);
    }
    return save(
        model,
        redirect,
        target,
        () ->
            consumption.saveReadings(
                propertyId,
                year,
                ConsumptionReadingService.HEATING_CONSUMPTION_KEY,
                changes,
                form.seen()),
        "Verbrauchswerte gespeichert.",
        year);
  }

  // ---- shared ----

  /** The page a form belongs to and the anchor of the form. */
  private record Target(long propertyId, int year, String anchor) {

    String url() {
      return "/costs/heating?propertyId=" + propertyId + "&year=" + year;
    }
  }

  /**
   * Runs a change and returns to the page; on an error the page is shown again with the input.
   *
   * @param nextYear the year shown after saving, so a new or moved entry is visible
   */
  private String save(
      Model model,
      RedirectAttributes redirect,
      Target target,
      Runnable change,
      String success,
      int nextYear) {
    if (options.properties().stream().noneMatch(p -> p.id() == target.propertyId())) {
      return failed(model, target, "Die Liegenschaft wurde nicht gefunden.");
    }
    try {
      change.run();
    } catch (OptimisticLockingFailureException | DataIntegrityViolationException e) {
      // the second one: someone saved the same new entry at the same moment, e.g. a double click
      LOG.info("Heating data of property {} not saved", target.propertyId(), e);
      model.addAttribute("reload", target.url());
      return failed(model, target, GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    } catch (BusinessException e) {
      return failed(model, target, e.getMessage());
    }
    redirect.addFlashAttribute("success", success);
    return "redirect:" + new Target(target.propertyId(), nextYear, target.anchor()).url();
  }

  /** A reading on 31.12. is also shown in the following year, as its opening stock. */
  private static int yearOf(LocalDate readingDate, int shownYear) {
    if (readingDate.equals(LocalDate.of(shownYear - 1, 12, 31))) {
      return shownYear;
    }
    return readingDate.getYear();
  }

  private String failed(Model model, Target target, String message) {
    model.addAttribute("error", message);
    model.addAttribute("errorAnchor", target.anchor());
    List<PropertySummary> properties = options.properties();
    return render(
        model,
        properties,
        properties.stream().filter(p -> p.id() == target.propertyId()).findFirst().orElse(null),
        target.year());
  }

  /** Forms that are already in the model (editing or after an error) are kept. */
  private String render(
      Model model, List<PropertySummary> properties, PropertySummary property, int year) {
    model.addAttribute("properties", properties);
    model.addAttribute("property", property);
    model.addAttribute("year", year);
    if (property != null) {
      addFuel(model, property.id(), year);
      addHeatingCosts(model, property.id(), year);
      addCo2(model, property.id(), year);
      addConsumption(model, property.id(), year);
    }
    return VIEW;
  }

  private void addFuel(Model model, long propertyId, int year) {
    List<FuelDeliveryDetails> deliveries = fuelEntries.deliveries(propertyId, year);
    List<FuelStockReadingDetails> readings = fuelEntries.stockReadings(propertyId, year);
    String unit = fuelEntries.unit(propertyId, year).orElse(null);
    model.addAttribute("deliveries", deliveries.stream().map(DeliveryRow::of).toList());
    model.addAttribute("readings", readings.stream().map(r -> ReadingRow.of(r, unit)).toList());
    try {
      model.addAttribute(
          "fuelLines",
          fuel.fuelCosts(propertyId, year).map(c -> HeatingView.lines(c, unit)).orElse(null));
    } catch (BusinessException e) {
      model.addAttribute("fuelProblem", e.getMessage());
    }
    if (!model.containsAttribute(DELIVERY_FORM)) {
      DeliveryForm form = new DeliveryForm();
      form.setUnit(unit);
      model.addAttribute(DELIVERY_FORM, form);
    }
    if (!model.containsAttribute(READING_FORM)) {
      model.addAttribute(READING_FORM, new ReadingForm());
    }
  }

  private void addHeatingCosts(Model model, long propertyId, int year) {
    try {
      model.addAttribute(
          "heatingLines",
          costs.heatingCostSplit(propertyId, year).map(HeatingView::lines).orElse(null));
    } catch (BusinessException e) {
      model.addAttribute("heatingProblem", e.getMessage());
    }
  }

  private void addCo2(Model model, long propertyId, int year) {
    try {
      Optional<Co2CostSplit> split = costs.co2CostSplit(propertyId, year);
      model.addAttribute(
          "co2",
          split
              .map(s ->
                  Co2View.of(
                      s, co2Tiers.tierNumber(propertyId, s.specificEmissions()).orElse(null)))
              .orElse(null));
    } catch (BusinessException e) {
      model.addAttribute("co2Problem", e.getMessage());
    }
    if (!model.containsAttribute(CO2_FORM)) {
      model.addAttribute(
          CO2_FORM, co2Costs.find(propertyId, year).map(Co2Form::of).orElseGet(Co2Form::new));
    }
  }

  private void addConsumption(Model model, long propertyId, int year) {
    List<ConsumptionSlot> slots =
        consumption.slots(propertyId, year, ConsumptionReadingService.HEATING_CONSUMPTION_KEY);
    if (!model.containsAttribute(CONSUMPTION_FORM)) {
      model.addAttribute(CONSUMPTION_FORM, ConsumptionForm.of(slots));
    }
    ConsumptionForm form = (ConsumptionForm) model.getAttribute(CONSUMPTION_FORM);
    model.addAttribute(
        "users",
        form.getRows().stream()
            .map(row ->
                slots.stream()
                    .filter(row::isFor)
                    .findFirst()
                    .map(UserRow::of)
                    .orElse(UserRow.UNKNOWN))
            .toList());
  }
}
