package de.immomaster.costs.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.CostService;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.FuelStockReadingDetails;
import de.immomaster.costs.HeatingCostSplit;
import de.immomaster.costs.internal.CostItemPageOptions;
import de.immomaster.masterdata.PropertySummary;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * "Heizung &amp; Verbrauch" per property and year: fuel deliveries and stock readings with the FIFO
 * fuel costs (F-33) and the resulting heating cost split (F-34). Everyone logged in may read; ADMIN
 * and CLERK may change (spec 3.3.1). The services enforce the same rule and reject changes in
 * released or closed periods (BR-08).
 */
@Controller
class HeatingController {

  static final String VIEW = "costs/heating";
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final String PROPERTY_NOT_FOUND = "Die Liegenschaft wurde nicht gefunden.";

  private final FuelService fuel;
  private final CostService costs;
  private final CostItemPageOptions options;
  private final Clock clock;

  HeatingController(
      FuelService fuel,
      CostService costs,
      CostItemPageOptions options,
      ObjectProvider<Clock> clock) {
    this.fuel = fuel;
    this.costs = costs;
    this.options = options;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  /** A delivery row of the fuel table. */
  record DeliveryRow(
      long id, long version, String date, String supplier, String quantity, String amount) {}

  /** A stock reading row of the fuel table. */
  record ReadingRow(String date, String quantity, String capacity, String method, String value) {}

  /** One line of a summary table: label and formatted value. */
  record Line(String label, String value) {}

  /**
   * Shows the heating page of a property and year; without parameters the first property and the
   * previous year (the one usually settled).
   *
   * @param delivery a delivery to edit, may be null
   */
  @GetMapping("/costs/heating")
  String show(
      @RequestParam(required = false) Long property,
      @RequestParam(required = false) Integer year,
      @RequestParam(required = false) Long delivery,
      Model model) {
    List<PropertySummary> properties = options.properties();
    int selectedYear = year != null ? year : LocalDate.now(clock).getYear() - 1;
    Optional<PropertySummary> selected =
        property != null
            ? properties.stream().filter(p -> p.id() == property).findFirst()
            : properties.stream().findFirst();
    if (property != null && selected.isEmpty()) {
      model.addAttribute("error", PROPERTY_NOT_FOUND);
    }
    DeliveryForm deliveryForm = new DeliveryForm();
    if (selected.isPresent() && delivery != null) {
      Optional<FuelDeliveryDetails> editing =
          fuel.deliveries(selected.get().id(), selectedYear).stream()
              .filter(d -> d.id() == delivery)
              .findFirst();
      if (editing.isPresent()) {
        deliveryForm = DeliveryForm.of(editing.get());
      } else {
        model.addAttribute("error", "Die Lieferung wurde nicht gefunden.");
      }
    }
    StockReadingForm readingForm = new StockReadingForm();
    readingForm.setDate(LocalDate.of(selectedYear, 12, 31));
    return render(
        model, properties, selected.orElse(null), selectedYear, deliveryForm, readingForm);
  }

  /** Records a new delivery, or changes the one in the form. */
  @PostMapping("/costs/heating/deliveries")
  @PreAuthorize(EDIT_ROLES)
  String saveDelivery(
      @RequestParam long property,
      @RequestParam int year,
      @ModelAttribute("deliveryForm") DeliveryForm form,
      Model model,
      RedirectAttributes redirect) {
    Optional<PropertySummary> selected = find(property);
    if (selected.isEmpty()) {
      redirect.addFlashAttribute("error", PROPERTY_NOT_FOUND);
      return "redirect:/costs/heating";
    }
    BigDecimal quantity = parse(form.getQuantity());
    BigDecimal amount = parse(form.getAmount());
    String error = null;
    if (form.getDate() == null) {
      error = "Bitte das Lieferdatum angeben.";
    } else if (quantity == null) {
      error = "Bitte die Liefermenge als Zahl angeben, z. B. 1.500,5.";
    } else if (amount == null) {
      error = "Bitte den Lieferbetrag als Zahl angeben, z. B. 1.234,56.";
    }
    if (error == null) {
      try {
        if (form.getId() == null) {
          fuel.recordDelivery(
              property,
              form.getDate(),
              blankToNull(form.getSupplier()),
              quantity,
              form.getUnit(),
              Money.of(amount));
        } else {
          fuel.updateDelivery(
              form.getId(),
              form.getDate(),
              blankToNull(form.getSupplier()),
              quantity,
              form.getUnit(),
              Money.of(amount),
              form.getVersion() == null ? -1 : form.getVersion());
        }
        redirect.addFlashAttribute("success", "Lieferung gespeichert.");
        return redirect(property, form.getDate().getYear());
      } catch (BusinessException e) {
        error = e.getMessage();
      } catch (OptimisticLockingFailureException e) {
        error = GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE;
      }
    }
    model.addAttribute("error", error);
    StockReadingForm readingForm = new StockReadingForm();
    readingForm.setDate(LocalDate.of(year, 12, 31));
    return render(model, options.properties(), selected.get(), year, form, readingForm);
  }

  /** Deletes a delivery. */
  @PostMapping("/costs/heating/deliveries/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String deleteDelivery(
      @PathVariable long id,
      @RequestParam long property,
      @RequestParam int year,
      @RequestParam long version,
      RedirectAttributes redirect) {
    try {
      fuel.deleteDelivery(id, version);
      redirect.addFlashAttribute("success", "Lieferung gelöscht.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return redirect(property, year);
  }

  /** Records or replaces the stock reading at a date. */
  @PostMapping("/costs/heating/stock-readings")
  @PreAuthorize(EDIT_ROLES)
  String saveStockReading(
      @RequestParam long property,
      @RequestParam int year,
      @ModelAttribute("readingForm") StockReadingForm form,
      Model model,
      RedirectAttributes redirect) {
    Optional<PropertySummary> selected = find(property);
    if (selected.isEmpty()) {
      redirect.addFlashAttribute("error", PROPERTY_NOT_FOUND);
      return "redirect:/costs/heating";
    }
    BigDecimal quantity = parse(form.getQuantity());
    boolean hasCapacity = !isBlank(form.getCapacity());
    boolean hasValue = !isBlank(form.getValue());
    BigDecimal capacity = hasCapacity ? parse(form.getCapacity()) : null;
    BigDecimal value = hasValue ? parse(form.getValue()) : null;
    String error = null;
    if (form.getDate() == null) {
      error = "Bitte den Stichtag der Ablesung angeben.";
    } else if (quantity == null) {
      error = "Bitte den Bestand als Zahl angeben, z. B. 11.065.";
    } else if (hasCapacity && capacity == null) {
      error = "Bitte die Lagerkapazität als Zahl angeben.";
    } else if (hasValue && value == null) {
      error = "Bitte den Wert des Bestands als Zahl angeben, z. B. 2.862,23.";
    }
    if (error == null) {
      try {
        fuel.recordStockReading(
            property,
            form.getDate(),
            quantity,
            capacity,
            blankToNull(form.getMethod()),
            value == null ? null : Money.of(value));
        redirect.addFlashAttribute("success", "Bestandsablesung gespeichert.");
        return redirect(property, year);
      } catch (BusinessException e) {
        error = e.getMessage();
      }
    }
    model.addAttribute("error", error);
    return render(model, options.properties(), selected.get(), year, new DeliveryForm(), form);
  }

  private String render(
      Model model,
      List<PropertySummary> properties,
      PropertySummary property,
      int year,
      DeliveryForm deliveryForm,
      StockReadingForm readingForm) {
    model.addAttribute("properties", properties);
    model.addAttribute("property", property);
    model.addAttribute("year", year);
    model.addAttribute("deliveryForm", deliveryForm);
    model.addAttribute("readingForm", readingForm);
    if (property == null) {
      return VIEW;
    }
    long propertyId = property.id();
    model.addAttribute(
        "deliveries",
        fuel.deliveries(propertyId, year).stream()
            .map(d ->
                new DeliveryRow(
                    d.id(),
                    d.version(),
                    d.deliveryDate().format(GERMAN_DATE),
                    d.supplier(),
                    quantity(d.quantity()) + " " + d.unit(),
                    d.amount().format()))
            .toList());
    model.addAttribute(
        "readings",
        fuel.stockReadings(propertyId, year).stream().map(HeatingController::row).toList());
    try {
      fuel.fuelCosts(propertyId, year)
          .ifPresent(f -> model.addAttribute("fuelCosts", fuelLines(f)));
    } catch (BusinessException e) {
      model.addAttribute("fuelError", e.getMessage());
    }
    try {
      costs
          .heatingCostSplit(propertyId, year)
          .ifPresent(s -> model.addAttribute("heating", heatingLines(s)));
    } catch (BusinessException e) {
      model.addAttribute("heatingError", e.getMessage());
    }
    return VIEW;
  }

  private static ReadingRow row(FuelStockReadingDetails r) {
    return new ReadingRow(
        r.readingDate().format(GERMAN_DATE),
        quantity(r.quantity()),
        r.capacity() == null ? "" : quantity(r.capacity()),
        r.determinationMethod() == null ? "" : r.determinationMethod(),
        r.stockValue() == null ? "" : r.stockValue().format());
  }

  private static List<Line> fuelLines(FuelCosts f) {
    return List.of(
        new Line("Anfangsbestand", quantity(f.openingQuantity())),
        new Line("Wert des Anfangsbestands", f.openingValue().format()),
        new Line("Geliefert", quantity(f.deliveredQuantity())),
        new Line("Lieferbeträge", f.deliveredAmount().format()),
        new Line("Endbestand (31.12.)", quantity(f.closingQuantity())),
        new Line("Wert des Endbestands (FIFO)", f.closingValue().format()),
        new Line("Verbrauch", quantity(f.consumption())),
        new Line("Brennstoffkosten", f.fuelCosts().format()));
  }

  private static List<Line> heatingLines(HeatingCostSplit s) {
    String share = decimal(s.heatingConsumptionShare()) + " %";
    String base = decimal(BigDecimal.valueOf(100).subtract(s.heatingConsumptionShare())) + " %";
    return List.of(
        new Line("Brennstoffkosten", s.fuelCosts().rounded().format()),
        new Line("Heiznebenkosten", s.heatingAncillaryCosts().rounded().format()),
        new Line("Heizkosten (H)", s.heatingCosts().rounded().format()),
        new Line(
            "Grundkosten (" + base + ", " + keyName(s.baseCostAllocationKey()) + ")",
            s.baseCosts().rounded().format()),
        new Line(
            "Verbrauchskosten (" + share + ", WVZ – Wärmeverbrauch)",
            s.consumptionCosts().rounded().format()));
  }

  private static String keyName(AllocationMethod key) {
    return key == AllocationMethod.AGT ? "AGT – Gradtage" : "NHN – Nutzfläche";
  }

  private Optional<PropertySummary> find(long property) {
    return options.properties().stream().filter(p -> p.id() == property).findFirst();
  }

  private static String redirect(long property, int year) {
    return "redirect:/costs/heating?property=" + property + "&year=" + year;
  }

  private static BigDecimal parse(String text) {
    return isBlank(text) ? null : GermanNumbers.parse(text);
  }

  private static boolean isBlank(String text) {
    return text == null || text.isBlank();
  }

  private static String blankToNull(String text) {
    return isBlank(text) ? null : text.trim();
  }

  /** A quantity, German, with up to 3 decimal places, e.g. "11.065" or "1.500,5". */
  private static String quantity(BigDecimal value) {
    return new DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.GERMANY))
        .format(value);
  }

  private static String decimal(BigDecimal value) {
    return new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.GERMANY))
        .format(value);
  }

  /** Form of a fuel delivery; numbers as German text. */
  public static class DeliveryForm {
    private Long id;
    private Long version;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    private String supplier;
    private String quantity;
    private String unit = "kg";
    private String amount;

    static DeliveryForm of(FuelDeliveryDetails d) {
      DeliveryForm form = new DeliveryForm();
      form.id = d.id();
      form.version = d.version();
      form.date = d.deliveryDate();
      form.supplier = d.supplier();
      form.quantity = quantity(d.quantity());
      form.unit = d.unit();
      form.amount = GermanNumbers.moneyInput(d.amount());
      return form;
    }

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }

    public LocalDate getDate() {
      return date;
    }

    public void setDate(LocalDate date) {
      this.date = date;
    }

    public String getSupplier() {
      return supplier;
    }

    public void setSupplier(String supplier) {
      this.supplier = supplier;
    }

    public String getQuantity() {
      return quantity;
    }

    public void setQuantity(String quantity) {
      this.quantity = quantity;
    }

    public String getUnit() {
      return unit;
    }

    public void setUnit(String unit) {
      this.unit = unit;
    }

    public String getAmount() {
      return amount;
    }

    public void setAmount(String amount) {
      this.amount = amount;
    }
  }

  /** Form of a stock reading; numbers as German text. */
  public static class StockReadingForm {
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate date;

    private String quantity;
    private String capacity;
    private String method;
    private String value;

    public LocalDate getDate() {
      return date;
    }

    public void setDate(LocalDate date) {
      this.date = date;
    }

    public String getQuantity() {
      return quantity;
    }

    public void setQuantity(String quantity) {
      this.quantity = quantity;
    }

    public String getCapacity() {
      return capacity;
    }

    public void setCapacity(String capacity) {
      this.capacity = capacity;
    }

    public String getMethod() {
      return method;
    }

    public void setMethod(String method) {
      this.method = method;
    }

    public String getValue() {
      return value;
    }

    public void setValue(String value) {
      this.value = value;
    }
  }
}
