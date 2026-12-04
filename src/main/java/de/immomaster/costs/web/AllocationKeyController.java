package de.immomaster.costs.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.AllocationKeyService;
import de.immomaster.costs.AllocationKeySummary;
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
 * Allocation key page (E-19): name and description of the seeded keys, as shown in the settlement
 * letter. Everyone logged in may read; only ADMIN may edit. The service enforces the same rule.
 */
@Controller
class AllocationKeyController {

  static final String VIEW = "costs/allocation-keys";
  private static final String REDIRECT = "redirect:/costs/allocation-keys";
  private static final String NOT_FOUND = "Der Umlageschlüssel wurde nicht gefunden.";

  private final AllocationKeyService allocationKeys;

  AllocationKeyController(AllocationKeyService allocationKeys) {
    this.allocationKeys = allocationKeys;
  }

  /** Shows the keys; with {@code edit} the edit form of that key. */
  @GetMapping("/costs/allocation-keys")
  String list(@RequestParam(required = false) String edit, Model model) {
    AllocationKeyForm form = new AllocationKeyForm();
    Optional<AllocationKeySummary> editing = parseId(edit).flatMap(allocationKeys::findById);
    if (edit != null && editing.isEmpty()) {
      model.addAttribute("error", NOT_FOUND);
    }
    editing.ifPresent(key -> {
      form.setName(key.name());
      form.setDescription(key.description());
      form.setVersion(key.version());
    });
    return render(model, form, editing.orElse(null));
  }

  /** Changes name and description of a key. */
  @PostMapping("/costs/allocation-keys/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  String update(
      @PathVariable long id,
      @ModelAttribute("form") AllocationKeyForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    AllocationKeySummary editing = allocationKeys.findById(id).orElse(null);
    if (editing == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return REDIRECT;
    }
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", "Die Eingaben konnten nicht gelesen werden.");
      return render(model, form, editing);
    }
    try {
      allocationKeys.update(id, form.getName(), form.getDescription(), form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, form, editing);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reloadId", id);
      return render(model, form, editing);
    }
    redirect.addFlashAttribute("success", "Umlageschlüssel " + editing.code() + " gespeichert.");
    return REDIRECT;
  }

  private String render(Model model, AllocationKeyForm form, AllocationKeySummary editing) {
    model.addAttribute("allocationKeys", allocationKeys.findAll());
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

  /** Form-backing object for editing an allocation key. */
  public static class AllocationKeyForm {

    private String name;
    private String description;
    private Long version;

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getDescription() {
      return description;
    }

    public void setDescription(String description) {
      this.description = description;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }
  }
}
