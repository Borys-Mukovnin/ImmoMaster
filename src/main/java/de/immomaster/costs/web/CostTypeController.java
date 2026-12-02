package de.immomaster.costs.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.CostTypeService;
import de.immomaster.costs.CostTypeSummary;
import java.util.Optional;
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
 * Cost type catalog page (F-30). Everyone logged in may read; ADMIN and CLERK may add and edit
 * (spec 3.3.1). The service enforces the same rule.
 */
@Controller
class CostTypeController {

  static final String VIEW = "costs/cost-types";
  private static final String REDIRECT = "redirect:/costs/cost-types";

  private final CostTypeService costTypes;

  CostTypeController(CostTypeService costTypes) {
    this.costTypes = costTypes;
  }

  /** Shows the catalog; with {@code edit} the edit form of that cost type. */
  @GetMapping("/costs/cost-types")
  String list(@RequestParam(required = false) String edit, Model model) {
    CostTypeForm form = new CostTypeForm();
    form.setAllocatable(true);
    Optional<CostTypeSummary> editing = parseId(edit).flatMap(costTypes::findById);
    if (edit != null && editing.isEmpty()) {
      model.addAttribute("error", "Die Kostenart wurde nicht gefunden.");
    }
    editing.ifPresent(type -> {
      form.setId(type.id());
      form.setName(type.name());
      form.setAllocatable(type.allocatable());
      form.setHeating(type.heating());
      form.setVersion(type.version());
    });
    return render(model, form, editing.orElse(null));
  }

  /** Adds a custom cost type. */
  @PostMapping("/costs/cost-types")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String create(
      @ModelAttribute("form") CostTypeForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    if (binding.hasErrors()) {
      model.addAttribute("error", "Die Eingaben konnten nicht gelesen werden.");
      return render(model, form, null);
    }
    try {
      costTypes.create(form.getName(), form.isAllocatable(), form.isHeating());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, form, null);
    }
    redirect.addFlashAttribute("success", "Kostenart „" + form.getName().strip() + "“ angelegt.");
    return REDIRECT;
  }

  /** Changes name and flags of a cost type. */
  @PostMapping("/costs/cost-types/{id}")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String update(
      @PathVariable long id,
      @ModelAttribute("form") CostTypeForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    form.setId(id);
    CostTypeSummary editing = costTypes.findById(id).orElse(null);
    if (editing == null) {
      // never fall back to the "new cost type" form: a resubmit would create a new type
      redirect.addFlashAttribute("error", "Die Kostenart wurde nicht gefunden.");
      return REDIRECT;
    }
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", "Die Eingaben konnten nicht gelesen werden.");
      return render(model, form, editing);
    }
    try {
      costTypes.update(
          id, form.getName(), form.isAllocatable(), form.isHeating(), form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, form, editing);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reloadId", id);
      return render(model, form, editing);
    }
    redirect.addFlashAttribute(
        "success", "Kostenart „" + form.getName().strip() + "“ gespeichert.");
    return REDIRECT;
  }

  private String render(Model model, CostTypeForm form, CostTypeSummary editing) {
    model.addAttribute("costTypes", costTypes.findAll());
    model.addAttribute("form", form);
    model.addAttribute("editing", editing);
    return VIEW;
  }

  private static Optional<Long> parseId(String id) {
    if (id == null || id.isBlank()) {
      return Optional.empty();
    }
    try {
      return Optional.of(Long.valueOf(id.trim()));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  /** Form-backing object for adding and editing a cost type. */
  public static class CostTypeForm {

    private Long id;
    private String name;
    private boolean allocatable;
    private boolean heating;
    private Long version;

    public Long getId() {
      return id;
    }

    public void setId(Long id) {
      this.id = id;
    }

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }

    public boolean isAllocatable() {
      return allocatable;
    }

    public void setAllocatable(boolean allocatable) {
      this.allocatable = allocatable;
    }

    public boolean isHeating() {
      return heating;
    }

    public void setHeating(boolean heating) {
      this.heating = heating;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }
}
