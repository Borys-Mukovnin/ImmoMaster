package de.immomaster.masterdata.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.internal.PropertyListColumn;
import de.immomaster.masterdata.internal.PropertyListRow;
import de.immomaster.masterdata.internal.PropertyListService;
import de.immomaster.masterdata.internal.PropertyListService.StatusFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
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
 * Property pages (F-01, UC-02): list, form and detail page with the units of the property. ADMIN
 * and CLERK edit; MANAGEMENT reads and gets the IBAN masked by the service (3.3.1).
 */
@Controller
class PropertyController {

  private static final String LIST_VIEW = "masterdata/properties";
  private static final String PROPERTY_VIEW = "masterdata/property";
  private static final String LIST = "redirect:/properties";
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String NOT_FOUND = "Die Liegenschaft wurde nicht gefunden.";

  /** Far beyond any real page. */
  private static final int MAX_PAGE = 1_000_000;

  private final PropertyService properties;
  private final RentalUnitService units;
  private final PropertyListService list;
  private final Validator validator;

  PropertyController(
      PropertyService properties,
      RentalUnitService units,
      PropertyListService list,
      Validator validator) {
    this.properties = properties;
    this.units = units;
    this.list = list;
    this.validator = validator;
  }

  /** The list; active properties unless the user chooses otherwise. */
  @GetMapping("/properties")
  String list(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) String status,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    StatusFilter filter = StatusFilter.parse(status);
    PropertyListColumn column = PropertyListColumn.parse(sort);
    boolean ascending = !"desc".equals(dir);
    int chosenPage = Math.clamp(page, 0, MAX_PAGE);
    Page<PropertyListRow> result = list.list(q, filter, column, ascending, chosenPage);
    model.addAttribute("q", q);
    model.addAttribute("status", filter.name().toLowerCase(Locale.ROOT));
    model.addAttribute("sort", column.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute(
        "columns",
        Pages.columns(
            PropertyListColumn.values(),
            column,
            ascending,
            PropertyListColumn::label,
            PropertyListColumn::param));
    model.addAttribute("rows", result.getContent());
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PropertyListService.PAGE_SIZE);
    model.addAttribute("total", result.getTotalElements());
    return LIST_VIEW;
  }

  /**
   * The property selector in the header (3.5, figure 7): leads to the occupancy overview of the
   * chosen property, or to the list for "Alle Liegenschaften".
   */
  @GetMapping("/properties/select")
  String select(@RequestParam(defaultValue = "") String propertyId) {
    // Anything but an ID (e.g. a hand-edited link) shows the list instead of an error page.
    return propertyId.matches("\\d{1,18}")
        ? "redirect:/properties/" + propertyId + "/occupancy"
        : LIST;
  }

  /** Empty form with the defaults of E-06. */
  @GetMapping("/properties/new")
  @PreAuthorize(EDIT_ROLES)
  String newProperty(Model model) {
    return render(model, null, PropertyForm.empty(), true);
  }

  /** Creates a property and opens its detail page. */
  @PostMapping("/properties")
  @PreAuthorize(EDIT_ROLES)
  String create(
      @ModelAttribute("form") PropertyForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    PropertyData data = form.toData(validator, binding);
    rejectTakenCode(data, null, binding);
    if (binding.hasErrors()) {
      model.addAttribute("error", Pages.CHECK_INPUT);
      return render(model, null, form, true);
    }
    long id;
    try {
      id = properties.create(data);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, null, form, true);
    }
    redirect.addFlashAttribute("success", "Liegenschaft angelegt.");
    return redirectTo(id);
  }

  /** Detail page: the form for ADMIN and CLERK, read-only otherwise. */
  @GetMapping("/properties/{id}")
  String show(
      @PathVariable long id, HttpServletRequest request, Model model, RedirectAttributes redirect) {
    Optional<PropertyDetails> property = properties.findDetails(id);
    if (property.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    return render(model, property.get(), PropertyForm.of(property.get()), Pages.mayEdit(request));
  }

  /** Changes a property. */
  @PostMapping("/properties/{id}")
  @PreAuthorize(EDIT_ROLES)
  String update(
      @PathVariable long id,
      @ModelAttribute("form") PropertyForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<PropertyDetails> property = properties.findDetails(id);
    if (property.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    PropertyData data = form.toData(validator, binding);
    rejectTakenCode(data, id, binding);
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", Pages.CHECK_INPUT);
      return render(model, property.get(), form, true);
    }
    try {
      properties.update(id, data, form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, property.get(), form, true);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return render(model, property.get(), form, true);
    }
    redirect.addFlashAttribute("success", "Liegenschaft gespeichert.");
    return redirectTo(id);
  }

  /** Deactivates a property; it keeps its data but is no longer offered for new leases. */
  @PostMapping("/properties/{id}/deactivate")
  @PreAuthorize(EDIT_ROLES)
  String deactivate(
      @PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    return setActive(id, false, version, "Liegenschaft deaktiviert.", redirect);
  }

  /** Reactivates a deactivated property. */
  @PostMapping("/properties/{id}/reactivate")
  @PreAuthorize(EDIT_ROLES)
  String reactivate(
      @PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    return setActive(id, true, version, "Liegenschaft wieder aktiviert.", redirect);
  }

  /**
   * Deletes a property without dependent data; otherwise the hint names the alternative (BR-10).
   */
  @PostMapping("/properties/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String delete(@PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    if (properties.findById(id).isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    try {
      properties.delete(id, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectTo(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectTo(id);
    }
    redirect.addFlashAttribute("success", "Liegenschaft gelöscht.");
    return LIST;
  }

  /**
   * Shows a code another property has at the field (BR-11). The service checks again, in case
   * someone takes the code in the meantime.
   */
  private void rejectTakenCode(PropertyData data, Long ownId, BindingResult binding) {
    if (data.code() == null || binding.hasFieldErrors("code")) {
      return;
    }
    properties
        .findByCode(data.code())
        .filter(other -> !other.id().equals(ownId))
        .ifPresent(other ->
            binding.rejectValue(
                "code",
                "taken",
                "Das Kürzel „"
                    + data.code()
                    + "“ ist schon an eine andere Liegenschaft vergeben."));
  }

  private String setActive(
      long id, boolean active, long version, String success, RedirectAttributes redirect) {
    if (properties.findById(id).isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    try {
      properties.setActive(id, active, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectTo(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectTo(id);
    }
    redirect.addFlashAttribute("success", success);
    return redirectTo(id);
  }

  /** {@code property} is the stored state, or null for a new one; {@code form} what is shown. */
  private String render(Model model, PropertyDetails property, PropertyForm form, boolean mayEdit) {
    model.addAttribute("form", form);
    model.addAttribute("property", property);
    model.addAttribute("editable", mayEdit);
    model.addAttribute("allocationKeys", Pages.ALLOCATION_KEYS);
    model.addAttribute("allocationKeyLabels", Pages.ALLOCATION_KEY_LABELS);
    if (property == null) {
      model.addAttribute("heading", "Neue Liegenschaft");
      return PROPERTY_VIEW;
    }
    model.addAttribute("heading", property.data().name());
    model.addAttribute("totalLivingArea", properties.totalLivingArea(property.id()));
    model.addAttribute("units", units.findByProperty(property.id()));
    model.addAttribute("typeLabels", Pages.TYPE_LABELS);
    model.addAttribute("dateFormat", Pages.GERMAN_DATE);
    return PROPERTY_VIEW;
  }

  private static String redirectTo(long id) {
    return "redirect:/properties/" + id;
  }
}
