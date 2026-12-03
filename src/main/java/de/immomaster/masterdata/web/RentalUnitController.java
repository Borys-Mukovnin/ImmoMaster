package de.immomaster.masterdata.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitDetails;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.UnitBlockData;
import de.immomaster.masterdata.UnitType;
import de.immomaster.masterdata.internal.RentalUnitListColumn;
import de.immomaster.masterdata.internal.RentalUnitListRow;
import de.immomaster.masterdata.internal.RentalUnitListService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validator;
import java.util.Arrays;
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
 * Rental unit pages (F-02, UC-02): the list across properties, the unit form and its blocks. ADMIN
 * and CLERK edit; MANAGEMENT reads (3.3.1). Occupancy and status per unit are on the occupancy
 * overview (F-03).
 */
@Controller
class RentalUnitController {

  private static final String LIST_VIEW = "masterdata/units";
  private static final String UNIT_VIEW = "masterdata/unit";
  private static final String LIST = "redirect:/units";
  private static final String EDIT_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String NOT_FOUND = "Die Mieteinheit wurde nicht gefunden.";
  private static final String PROPERTY_NOT_FOUND = "Die Liegenschaft wurde nicht gefunden.";
  private static final String BLOCK_NOT_FOUND = "Die Sperre wurde nicht gefunden.";

  /** Far beyond any real page. */
  private static final int MAX_PAGE = 1_000_000;

  private final RentalUnitService units;
  private final PropertyService properties;
  private final RentalUnitListService list;
  private final Validator validator;

  RentalUnitController(
      RentalUnitService units,
      PropertyService properties,
      RentalUnitListService list,
      Validator validator) {
    this.units = units;
    this.properties = properties;
    this.list = list;
    this.validator = validator;
  }

  /** The list across properties, filtered by property and type. */
  @GetMapping("/units")
  String list(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) String property,
      @RequestParam(required = false) String type,
      @RequestParam(required = false) String sort,
      @RequestParam(required = false) String dir,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    Long propertyId = parseId(property);
    UnitType unitType = parseType(type);
    RentalUnitListColumn column = RentalUnitListColumn.parse(sort);
    boolean ascending = !"desc".equals(dir);
    int chosenPage = Math.clamp(page, 0, MAX_PAGE);
    Page<RentalUnitListRow> result =
        list.list(propertyId, unitType, q, column, ascending, chosenPage);
    model.addAttribute("q", q);
    model.addAttribute("property", propertyId);
    model.addAttribute("type", unitType == null ? null : unitType.name());
    model.addAttribute("properties", properties.findAll());
    model.addAttribute("typeOptions", Pages.TYPE_OPTIONS);
    model.addAttribute("typeLabels", Pages.TYPE_LABELS);
    model.addAttribute("dateFormat", Pages.GERMAN_DATE);
    model.addAttribute("sort", column.param());
    model.addAttribute("dir", ascending ? "asc" : "desc");
    model.addAttribute(
        "columns",
        Pages.columns(
            RentalUnitListColumn.values(),
            column,
            ascending,
            RentalUnitListColumn::label,
            RentalUnitListColumn::param));
    model.addAttribute("rows", result.getContent());
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", RentalUnitListService.PAGE_SIZE);
    model.addAttribute("total", result.getTotalElements());
    return LIST_VIEW;
  }

  /** Empty form for a new unit of a property. */
  @GetMapping("/properties/{propertyId}/units/new")
  @PreAuthorize(EDIT_ROLES)
  String newUnit(@PathVariable long propertyId, Model model, RedirectAttributes redirect) {
    Optional<PropertySummary> property = properties.findById(propertyId);
    if (property.isEmpty()) {
      redirect.addFlashAttribute("error", PROPERTY_NOT_FOUND);
      return "redirect:/properties";
    }
    return render(model, property.get(), null, new RentalUnitForm(), null, true);
  }

  /** Creates a unit and opens its detail page, where blocks can be added. */
  @PostMapping("/properties/{propertyId}/units")
  @PreAuthorize(EDIT_ROLES)
  String create(
      @PathVariable long propertyId,
      @ModelAttribute("form") RentalUnitForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<PropertySummary> property = properties.findById(propertyId);
    if (property.isEmpty()) {
      redirect.addFlashAttribute("error", PROPERTY_NOT_FOUND);
      return "redirect:/properties";
    }
    RentalUnitData data = form.toData(validator, binding);
    rejectTakenCode(propertyId, data, null, binding);
    if (binding.hasErrors()) {
      model.addAttribute("error", Pages.CHECK_INPUT);
      return render(model, property.get(), null, form, null, true);
    }
    long id;
    try {
      id = units.create(propertyId, data);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, property.get(), null, form, null, true);
    }
    redirect.addFlashAttribute("success", "Mieteinheit angelegt.");
    return redirectTo(id);
  }

  /** Detail page: the form and the blocks for ADMIN and CLERK, read-only otherwise. */
  @GetMapping("/units/{id}")
  String show(
      @PathVariable long id, HttpServletRequest request, Model model, RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    return render(
        model,
        propertyOf(unit.get()),
        unit.get(),
        RentalUnitForm.of(unit.get()),
        null,
        Pages.mayEdit(request));
  }

  /** Changes a unit; its blocks stay. */
  @PostMapping("/units/{id}")
  @PreAuthorize(EDIT_ROLES)
  String update(
      @PathVariable long id,
      @ModelAttribute("form") RentalUnitForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    PropertySummary property = propertyOf(unit.get());
    RentalUnitData data = form.toData(validator, binding);
    rejectTakenCode(unit.get().propertyId(), data, id, binding);
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", Pages.CHECK_INPUT);
      return render(model, property, unit.get(), form, null, true);
    }
    try {
      units.update(id, data, form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, property, unit.get(), form, null, true);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return render(model, property, unit.get(), form, null, true);
    }
    redirect.addFlashAttribute("success", "Mieteinheit gespeichert.");
    return redirectTo(id);
  }

  /** Deletes a unit without dependent data; otherwise the hint names the alternative (BR-10). */
  @PostMapping("/units/{id}/delete")
  @PreAuthorize(EDIT_ROLES)
  String delete(@PathVariable long id, @RequestParam long version, RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    try {
      units.delete(id, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectTo(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectTo(id);
    }
    redirect.addFlashAttribute("success", "Mieteinheit gelöscht.");
    return "redirect:/properties/" + unit.get().propertyId();
  }

  /** Adds a block with period and reason. */
  @PostMapping("/units/{id}/blocks")
  @PreAuthorize(EDIT_ROLES)
  String addBlock(
      @PathVariable long id,
      @ModelAttribute("block") UnitBlockForm block,
      Model model,
      RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty()) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    block.setId(null);
    UnitBlockData data = block.toData(validator);
    if (block.hasErrors()) {
      return renderBlockError(model, unit.get(), block, Pages.CHECK_INPUT);
    }
    try {
      units.addBlock(id, data);
    } catch (BusinessException e) {
      return renderBlockError(model, unit.get(), block, e.getMessage());
    }
    redirect.addFlashAttribute("success", "Sperre hinzugefügt.");
    return redirectTo(id);
  }

  /** Changes period and reason of a block. */
  @PostMapping("/units/{id}/blocks/{blockId}")
  @PreAuthorize(EDIT_ROLES)
  String updateBlock(
      @PathVariable long id,
      @PathVariable long blockId,
      @ModelAttribute("block") UnitBlockForm block,
      Model model,
      RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty() || !hasBlock(unit.get(), blockId)) {
      redirect.addFlashAttribute("error", unit.isEmpty() ? NOT_FOUND : BLOCK_NOT_FOUND);
      return unit.isEmpty() ? LIST : redirectTo(id);
    }
    block.setId(blockId);
    UnitBlockData data = block.toData(validator);
    if (block.hasErrors() || block.getVersion() == null) {
      return renderBlockError(model, unit.get(), block, Pages.CHECK_INPUT);
    }
    try {
      units.updateBlock(blockId, data, block.getVersion());
    } catch (BusinessException e) {
      return renderBlockError(model, unit.get(), block, e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("reload", true);
      return renderBlockError(
          model, unit.get(), block, GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    redirect.addFlashAttribute("success", "Sperre gespeichert.");
    return redirectTo(id);
  }

  /** Removes a block, so the unit can be rented again in that period. */
  @PostMapping("/units/{id}/blocks/{blockId}/delete")
  @PreAuthorize(EDIT_ROLES)
  String removeBlock(
      @PathVariable long id,
      @PathVariable long blockId,
      @RequestParam long version,
      RedirectAttributes redirect) {
    Optional<RentalUnitDetails> unit = units.findDetails(id);
    if (unit.isEmpty() || !hasBlock(unit.get(), blockId)) {
      redirect.addFlashAttribute("error", unit.isEmpty() ? NOT_FOUND : BLOCK_NOT_FOUND);
      return unit.isEmpty() ? LIST : redirectTo(id);
    }
    try {
      units.removeBlock(blockId, version);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
      return redirectTo(id);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return redirectTo(id);
    }
    redirect.addFlashAttribute("success", "Sperre entfernt.");
    return redirectTo(id);
  }

  /**
   * Shows a code another unit of the property has at the field (BR-01, BR-11). The service checks
   * again, in case someone takes the code in the meantime.
   */
  private void rejectTakenCode(
      long propertyId, RentalUnitData data, Long ownId, BindingResult binding) {
    if (data.code() == null || binding.hasFieldErrors("code")) {
      return;
    }
    units
        .findByCode(propertyId, data.code())
        .filter(other -> !other.id().equals(ownId))
        .ifPresent(other ->
            binding.rejectValue(
                "code",
                "taken",
                "Das Kürzel „" + data.code() + "“ ist in dieser Liegenschaft schon vergeben."));
  }

  private String renderBlockError(
      Model model, RentalUnitDetails unit, UnitBlockForm block, String error) {
    model.addAttribute("error", error);
    return render(model, propertyOf(unit), unit, RentalUnitForm.of(unit), block, true);
  }

  /**
   * {@code unit} is the stored state, or null for a new one; {@code form} what is shown. {@code
   * failedBlock} is a block form with errors, shown instead of the stored block or the empty form.
   */
  private String render(
      Model model,
      PropertySummary property,
      RentalUnitDetails unit,
      RentalUnitForm form,
      UnitBlockForm failedBlock,
      boolean mayEdit) {
    model.addAttribute("form", form);
    model.addAttribute("unit", unit);
    model.addAttribute("property", property);
    model.addAttribute("editable", mayEdit);
    model.addAttribute("typeOptions", Pages.TYPE_OPTIONS);
    model.addAttribute("typeLabels", Pages.TYPE_LABELS);
    model.addAttribute("dateFormat", Pages.GERMAN_DATE);
    if (unit == null) {
      model.addAttribute("heading", "Neue Mieteinheit");
      return UNIT_VIEW;
    }
    model.addAttribute("heading", "Mieteinheit " + unit.data().code());
    model.addAttribute(
        "blocks",
        unit.blocks().stream()
            .map(b ->
                failedBlock != null && b.id().equals(failedBlock.getId())
                    ? failedBlock
                    : UnitBlockForm.of(b))
            .toList());
    model.addAttribute(
        "newBlock",
        failedBlock != null && failedBlock.getId() == null ? failedBlock : new UnitBlockForm());
    return UNIT_VIEW;
  }

  private PropertySummary propertyOf(RentalUnitDetails unit) {
    return properties.findById(unit.propertyId()).orElseThrow();
  }

  private static boolean hasBlock(RentalUnitDetails unit, long blockId) {
    return unit.blocks().stream().anyMatch(b -> b.id() == blockId);
  }

  /** An unknown or malformed property means all properties. */
  private static Long parseId(String value) {
    if (value == null || !value.matches("\\d{1,18}")) {
      return null;
    }
    return Long.valueOf(value);
  }

  /** An unknown type means all types. */
  private static UnitType parseType(String value) {
    return Arrays.stream(UnitType.values())
        .filter(t -> t.name().equals(value))
        .findFirst()
        .orElse(null);
  }

  private static String redirectTo(long id) {
    return "redirect:/units/" + id;
  }
}
