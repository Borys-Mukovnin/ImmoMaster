package de.immomaster.costs.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.CostItemData;
import de.immomaster.costs.CostItemDetails;
import de.immomaster.costs.CostItemService;
import de.immomaster.costs.CostTypeService;
import de.immomaster.costs.CostTypeSummary;
import de.immomaster.costs.InvoiceData;
import de.immomaster.costs.InvoiceDetails;
import de.immomaster.costs.InvoiceService;
import de.immomaster.costs.internal.CostItemPageOptions;
import de.immomaster.costs.internal.CostItemPageOptions.AllocationKeyOption;
import de.immomaster.masterdata.PropertySummary;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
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
 * Cost items per property and settlement year with their invoices (F-31, F-32). Everyone logged in
 * may read; ADMIN and CLERK may change (spec 3.3.1). The services enforce the same rule and reject
 * changes in released or closed periods (BR-08).
 */
@Controller
class CostItemController {

  static final String LIST_VIEW = "costs/index";
  static final String ITEM_VIEW = "costs/cost-item";
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final String ITEM_NOT_FOUND = "Die Kostenposition wurde nicht gefunden.";
  private static final String INVOICE_NOT_FOUND = "Der Beleg wurde nicht gefunden.";
  private static final String CHECK_INPUT = "Bitte die markierten Eingaben prüfen.";
  private static final String UNREADABLE = "Die Eingaben konnten nicht gelesen werden.";

  private final CostItemService items;
  private final InvoiceService invoices;
  private final CostTypeService costTypes;
  private final CostItemPageOptions options;
  private final Clock clock;

  CostItemController(
      CostItemService items,
      InvoiceService invoices,
      CostTypeService costTypes,
      CostItemPageOptions options,
      ObjectProvider<Clock> clock) {
    this.items = items;
    this.invoices = invoices;
    this.costTypes = costTypes;
    this.options = options;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  // ---- list ----

  /**
   * Shows the cost items of a property and year; without parameters the first property, now. The
   * pre-check of the settlement links here with {@code propertyId} (UC-10).
   */
  @GetMapping("/costs")
  String list(
      @RequestParam(name = "property", required = false) Long chosen,
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) Integer year,
      Model model) {
    Long property = chosen != null ? chosen : propertyId;
    List<PropertySummary> properties = options.properties();
    int selectedYear = year != null ? year : LocalDate.now(clock).getYear();
    Optional<PropertySummary> selected =
        property != null ? find(properties, property) : properties.stream().findFirst();
    if (property != null && selected.isEmpty()) {
      model.addAttribute("error", "Die Liegenschaft wurde nicht gefunden.");
    }
    model.addAttribute("properties", properties);
    model.addAttribute("property", selected.orElse(null));
    model.addAttribute("year", selectedYear);
    selected.ifPresent(p -> {
      List<CostItemDetails> found = items.findByPropertyAndYear(p.id(), selectedYear);
      Lookups lookups = lookups();
      model.addAttribute("rows", found.stream().map(lookups::row).toList());
      model.addAttribute(
          "total", Money.sum(found.stream().map(CostItemDetails::amount).toList()).format());
    });
    return LIST_VIEW;
  }

  /** Copies the items of the previous year that are not ended (F-31). */
  @PostMapping("/costs/copy-previous-year")
  @PreAuthorize(EDIT_ROLES)
  String copyFromPreviousYear(
      @RequestParam long property, @RequestParam int year, RedirectAttributes redirect) {
    try {
      int copied = items.copyFromPreviousYear(property, year);
      redirect.addFlashAttribute(
          "success",
          copied == 0
              ? "Aus " + (year - 1) + " gab es keine neuen Positionen zu übernehmen."
              : copied
                  + (copied == 1 ? " Position" : " Positionen")
                  + " aus "
                  + (year - 1)
                  + " übernommen.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return redirectToList(property, year);
  }

  // ---- cost item ----

  /** Shows the form for a new cost item. */
  @GetMapping("/costs/items/new")
  String newItem(
      @RequestParam long property,
      @RequestParam int year,
      Model model,
      RedirectAttributes redirect) {
    if (find(options.properties(), property).isEmpty()) {
      redirect.addFlashAttribute("error", "Die Liegenschaft wurde nicht gefunden.");
      return "redirect:/costs";
    }
    return renderItem(model, null, property, year, new CostItemForm(), null);
  }

  /** Adds a cost item and opens it, so invoices can be entered next. */
  @PostMapping("/costs/items")
  @PreAuthorize(EDIT_ROLES)
  String create(
      @RequestParam long property,
      @RequestParam int year,
      @ModelAttribute("form") CostItemForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    CostItemData data = form.toData(binding);
    if (data == null) {
      model.addAttribute("error", CHECK_INPUT);
      return renderItem(model, null, property, year, form, null);
    }
    long id;
    try {
      id = items.create(property, year, data);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderItem(model, null, property, year, form, null);
    }
    redirect.addFlashAttribute("success", "Kostenposition „" + data.name().strip() + "“ angelegt.");
    return redirectToItem(id);
  }

  /** Shows a cost item with its invoices; with {@code invoice} the edit form of that invoice. */
  @GetMapping("/costs/items/{id}")
  String show(
      @PathVariable long id,
      @RequestParam(required = false) Long invoice,
      Model model,
      RedirectAttributes redirect) {
    Optional<CostItemDetails> item = items.findById(id);
    if (item.isEmpty()) {
      redirect.addFlashAttribute("error", ITEM_NOT_FOUND);
      return "redirect:/costs";
    }
    InvoiceDetails editing = null;
    if (invoice != null) {
      editing = invoices.findById(invoice).filter(i -> i.costItemId() == id).orElse(null);
      if (editing == null) {
        model.addAttribute("error", INVOICE_NOT_FOUND);
      }
    }
    InvoiceForm invoiceForm = editing != null ? InvoiceForm.of(editing) : new InvoiceForm();
    model.addAttribute("invoiceForm", invoiceForm);
    return renderItem(
        model,
        item.get(),
        0,
        0,
        CostItemForm.of(item.get()),
        editing == null ? null : editing.id());
  }

  /** Changes the fields of a cost item. */
  @PostMapping("/costs/items/{id}")
  @PreAuthorize(EDIT_ROLES)
  String update(
      @PathVariable long id,
      @ModelAttribute("form") CostItemForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<CostItemDetails> item = items.findById(id);
    if (item.isEmpty()) {
      redirect.addFlashAttribute("error", ITEM_NOT_FOUND);
      return "redirect:/costs";
    }
    CostItemData data = form.toData(binding);
    if (data == null || form.getVersion() == null) {
      model.addAttribute("error", data == null ? CHECK_INPUT : UNREADABLE);
      return renderItem(model, item.get(), 0, 0, form, null);
    }
    try {
      items.update(id, data, form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderItem(model, item.get(), 0, 0, form, null);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return renderItem(model, item.get(), 0, 0, form, null);
    }
    redirect.addFlashAttribute("success", "Kostenposition gespeichert.");
    return redirectToItem(id);
  }

  /** Ends a cost item for its year, or takes the end back. */
  @PostMapping("/costs/items/{id}/ended")
  @PreAuthorize(EDIT_ROLES)
  String setEnded(
      @PathVariable long id,
      @RequestParam boolean ended,
      @RequestParam long version,
      RedirectAttributes redirect) {
    String message = ended ? "Kostenposition beendet." : "Beenden zurückgenommen.";
    return write(redirect, redirectToItem(id), message, () -> items.setEnded(id, ended, version));
  }

  /** Deletes a cost item without invoices and goes back to the list of its year. */
  @PostMapping("/costs/items/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String delete(@PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    Optional<CostItemDetails> item = items.findById(id);
    if (item.isEmpty()) {
      redirect.addFlashAttribute("error", ITEM_NOT_FOUND);
      return "redirect:/costs";
    }
    try {
      items.delete(id, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectToItem(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectToItem(id);
    }
    redirect.addFlashAttribute(
        "success", "Kostenposition „" + item.get().data().name() + "“ gelöscht.");
    return redirectToList(item.get().propertyId(), item.get().year());
  }

  // ---- invoices ----

  /** Adds an invoice to the cost item of its settlement year (F-32, E-09). */
  @PostMapping("/costs/items/{id}/invoices")
  @PreAuthorize(EDIT_ROLES)
  String createInvoice(
      @PathVariable long id,
      @ModelAttribute("invoiceForm") InvoiceForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<CostItemDetails> item = items.findById(id);
    if (item.isEmpty()) {
      redirect.addFlashAttribute("error", ITEM_NOT_FOUND);
      return "redirect:/costs";
    }
    InvoiceData data = form.toData(binding);
    if (data == null) {
      model.addAttribute("error", CHECK_INPUT);
      return renderItem(model, item.get(), 0, 0, CostItemForm.of(item.get()), null);
    }
    long invoiceId;
    try {
      invoiceId = invoices.create(id, data);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderItem(model, item.get(), 0, 0, CostItemForm.of(item.get()), null);
    }
    savedInvoice(redirect, id, invoiceId);
    return redirectToItem(id);
  }

  /** Changes an invoice; a changed settlement year moves it to the matching item of that year. */
  @PostMapping("/costs/items/{id}/invoices/{invoiceId}")
  @PreAuthorize(EDIT_ROLES)
  String updateInvoice(
      @PathVariable long id,
      @PathVariable long invoiceId,
      @ModelAttribute("invoiceForm") InvoiceForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<CostItemDetails> item = items.findById(id);
    if (item.isEmpty()
        || invoices.findById(invoiceId).filter(i -> i.costItemId() == id).isEmpty()) {
      redirect.addFlashAttribute("error", item.isEmpty() ? ITEM_NOT_FOUND : INVOICE_NOT_FOUND);
      return item.isEmpty() ? "redirect:/costs" : redirectToItem(id);
    }
    CostItemForm itemForm = CostItemForm.of(item.get());
    InvoiceData data = form.toData(binding);
    if (data == null || form.getVersion() == null) {
      model.addAttribute("error", data == null ? CHECK_INPUT : UNREADABLE);
      return renderItem(model, item.get(), 0, 0, itemForm, invoiceId);
    }
    try {
      invoices.update(invoiceId, data, form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderItem(model, item.get(), 0, 0, itemForm, invoiceId);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return renderItem(model, item.get(), 0, 0, itemForm, invoiceId);
    }
    savedInvoice(redirect, id, invoiceId);
    return redirectToItem(id);
  }

  /** Deletes an invoice. */
  @PostMapping("/costs/items/{id}/invoices/{invoiceId}/delete")
  @PreAuthorize(EDIT_ROLES)
  String deleteInvoice(
      @PathVariable long id,
      @PathVariable long invoiceId,
      @RequestParam long version,
      RedirectAttributes redirect) {
    if (invoices.findById(invoiceId).filter(i -> i.costItemId() == id).isEmpty()) {
      redirect.addFlashAttribute("error", INVOICE_NOT_FOUND);
      return redirectToItem(id);
    }
    return write(
        redirect, redirectToItem(id), "Beleg gelöscht.", () -> invoices.delete(invoiceId, version));
  }

  // ---- helpers ----

  /**
   * Tells where a saved invoice went: per E-09 it can belong to the item of another year (F-32).
   */
  private void savedInvoice(RedirectAttributes redirect, long itemId, long invoiceId) {
    Optional<InvoiceDetails> saved = invoices.findById(invoiceId);
    if (saved.isPresent() && saved.get().costItemId() != itemId) {
      redirect.addFlashAttribute(
          "success",
          "Beleg gespeichert. Er gehört zum Abrechnungsjahr "
              + saved.get().settlementYear()
              + " und steht deshalb bei der Kostenposition dieses Jahres.");
      redirect.addFlashAttribute("movedToItemId", saved.get().costItemId());
    } else {
      redirect.addFlashAttribute("success", "Beleg gespeichert.");
    }
  }

  private String write(
      RedirectAttributes redirect, String target, String success, Runnable action) {
    try {
      action.run();
      redirect.addFlashAttribute("success", success);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return target;
  }

  /**
   * Renders the item page. For a new item, {@code item} is null and property and year come from the
   * parameters.
   */
  private String renderItem(
      Model model,
      CostItemDetails item,
      long propertyId,
      int year,
      CostItemForm form,
      Long editingInvoiceId) {
    long property = item != null ? item.propertyId() : propertyId;
    int itemYear = item != null ? item.year() : year;
    Lookups lookups = lookups();
    model.addAttribute("item", item == null ? null : lookups.row(item));
    model.addAttribute("form", form);
    model.addAttribute("propertyId", property);
    model.addAttribute(
        "propertyName",
        find(options.properties(), property).map(PropertySummary::name).orElse("–"));
    model.addAttribute("year", itemYear);
    model.addAttribute("costTypes", costTypes.findAll());
    model.addAttribute("allocationKeys", lookups.keys().values());
    model.addAttribute("editingInvoiceId", editingInvoiceId);
    if (!model.containsAttribute("invoiceForm")) {
      model.addAttribute("invoiceForm", new InvoiceForm());
    }
    if (item != null) {
      List<InvoiceDetails> found = invoices.findByCostItem(item.id());
      model.addAttribute("invoices", found.stream().map(CostItemController::invoiceRow).toList());
      model.addAttribute(
          "invoiceTotal", Money.sum(found.stream().map(InvoiceDetails::amount).toList()).format());
    }
    return ITEM_VIEW;
  }

  private static InvoiceRow invoiceRow(InvoiceDetails invoice) {
    return new InvoiceRow(
        invoice.id(),
        invoice.invoiceDate().format(GERMAN_DATE),
        invoice.invoiceNumber(),
        invoice.servicePeriod().start().format(GERMAN_DATE)
            + " – "
            + invoice.servicePeriod().end().format(GERMAN_DATE),
        invoice.amount().format(),
        invoice.version());
  }

  private Lookups lookups() {
    return new Lookups(
        costTypes.findAll().stream()
            .collect(Collectors.toMap(CostTypeSummary::id, CostTypeSummary::name)),
        options.allocationKeys().stream()
            .collect(
                Collectors.toMap(
                    AllocationKeyOption::id,
                    Function.identity(),
                    (a, b) -> a,
                    LinkedHashMap::new)));
  }

  private static Optional<PropertySummary> find(List<PropertySummary> properties, long id) {
    return properties.stream().filter(p -> p.id() == id).findFirst();
  }

  private static String redirectToList(long property, int year) {
    return "redirect:/costs?property=" + property + "&year=" + year;
  }

  private static String redirectToItem(long id) {
    return "redirect:/costs/items/" + id;
  }

  /** Names of cost types and allocation keys by ID. */
  private record Lookups(Map<Long, String> costTypeNames, Map<Long, AllocationKeyOption> keys) {

    CostItemRow row(CostItemDetails item) {
      CostItemData data = item.data();
      AllocationKeyOption key = keys.get(data.allocationKeyId());
      return new CostItemRow(
          item.id(),
          costTypeNames.getOrDefault(data.costTypeId(), "–"),
          data.name(),
          key == null ? "–" : key.label(),
          GermanNumbers.decimal(data.allocationFactor()),
          data.costGroup(),
          data.contractor(),
          data.reference(),
          item.amount().format(),
          item.ended(),
          item.hasInvoices(),
          item.version());
    }
  }

  /**
   * A cost item as shown in the list and the page header (F-31).
   *
   * @param id the cost item
   * @param costType the cost type's name
   * @param name the item's name
   * @param allocationKey the allocation key, e.g. "NHN – Wohnfläche"
   * @param allocationFactor the factor, e.g. "1,0"
   * @param costGroup the cost group, may be null
   * @param contractor the contractor, may be null
   * @param reference the contract reference, may be null
   * @param amount the sum of invoices, e.g. "1.234,56 €"
   * @param ended whether the item is ended for its year
   * @param hasInvoices whether it has invoices (then it can't be deleted)
   * @param version the version for ending and deleting (F-85)
   */
  record CostItemRow(
      long id,
      String costType,
      String name,
      String allocationKey,
      String allocationFactor,
      String costGroup,
      String contractor,
      String reference,
      String amount,
      boolean ended,
      boolean hasInvoices,
      long version) {}

  /**
   * An invoice as shown in the table of its cost item (F-32).
   *
   * @param id the invoice
   * @param date the invoice date, e.g. "12.01.2026"
   * @param number number or reference, may be null
   * @param servicePeriod e.g. "01.11.2025 – 31.12.2025"
   * @param amount e.g. "120,00 €"
   * @param version the version for deleting (F-85)
   */
  record InvoiceRow(
      long id, String date, String number, String servicePeriod, String amount, long version) {}
}
