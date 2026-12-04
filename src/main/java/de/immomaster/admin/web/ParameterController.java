package de.immomaster.admin.web;

import de.immomaster.admin.internal.parameter.ParameterType;
import de.immomaster.admin.internal.parameter.ParameterView;
import de.immomaster.admin.internal.parameter.SystemParameterService;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** System parameter pages (F-84, UC-14), ADMIN only. The service enforces the same rule. */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class ParameterController {

  static final String LIST_VIEW = "admin/parameters";
  static final String FORM_VIEW = "admin/parameter";
  private static final String LIST = "redirect:/admin/parameters";
  private static final String NOT_FOUND = "Der Systemparameter wurde nicht gefunden.";
  private static final String UNREADABLE = "Die Eingaben konnten nicht gelesen werden.";

  private final SystemParameterService parameters;

  ParameterController(SystemParameterService parameters) {
    this.parameters = parameters;
  }

  /** Lists all parameters with their current value. */
  @GetMapping("/admin/parameters")
  String list(Model model) {
    model.addAttribute("parameters", parameters.findAll());
    return LIST_VIEW;
  }

  /** Shows the edit form of a parameter. */
  @GetMapping("/admin/parameters/{key}")
  String edit(@PathVariable String key, Model model, RedirectAttributes redirect) {
    ParameterView parameter = parameters.findByKey(key).orElse(null);
    if (parameter == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    return renderForm(model, ParameterForm.of(parameter), parameter);
  }

  /** Changes the value of a parameter. */
  @PostMapping("/admin/parameters/{key}")
  String update(
      @PathVariable String key,
      @ModelAttribute("form") ParameterForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    ParameterView parameter = parameters.findByKey(key).orElse(null);
    if (parameter == null) {
      redirect.addFlashAttribute("error", NOT_FOUND);
      return LIST;
    }
    if (binding.hasErrors() || form.getVersion() == null) {
      model.addAttribute("error", UNREADABLE);
      return renderForm(model, form, parameter);
    }
    try {
      parameters.update(key, form.toStoredValue(parameter.type()), form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return renderForm(model, form, parameter);
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("stale", true);
      return renderForm(model, form, parameter);
    }
    redirect.addFlashAttribute("success", "Systemparameter „" + key + "“ gespeichert.");
    return LIST;
  }

  private String renderForm(Model model, ParameterForm form, ParameterView parameter) {
    if (parameter.type() == ParameterType.CO2_TIERS) {
      form.addEmptyTiers();
    }
    model.addAttribute("form", form);
    model.addAttribute("parameter", parameter);
    model.addAttribute("components", parameters.allocationComponents());
    return FORM_VIEW;
  }
}
