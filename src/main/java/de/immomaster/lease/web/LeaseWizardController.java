package de.immomaster.lease.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.lease.LeaseData;
import de.immomaster.lease.LeaseDraft;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseUnitData;
import de.immomaster.lease.LeaseWriteService;
import de.immomaster.lease.OccupancyConflict;
import de.immomaster.lease.OccupancyConflictException;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.web.LeaseWizardForm.PartyRow;
import de.immomaster.lease.web.LeaseWizardForm.UnitRow;
import de.immomaster.lease.web.LeaseWizardView.UnitOption;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Wizard „Mietvertrag anlegen“ (F-10, UC-04, figure 9) in 4 steps: Einheit & Zeitraum,
 * Mietparteien, Konditionen, Zusammenfassung. Every „Weiter“ runs the checks of that step on the
 * server, including the occupancy check (F-16, UC-17). Only ADMIN and CLERK (spec 3.3.1).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
class LeaseWizardController {

  static final String URL = "/leases/new";
  private static final String VIEW = "lease/new";
  private static final String OCCUPANCY_CODE = "occupancy";
  private static final String OCCUPANCY_SHORT =
      "Die Einheit ist im gewählten Zeitraum bereits belegt.";
  private static final String OCCUPANCY_HINT =
      " Wählen Sie einen Beginn ab dem Vertragsende oder eine andere Einheit.";
  private static final Set<String> STEP_THREE_FIELDS =
      Set.of(
          "baseRent",
          "prepaymentOperating",
          "prepaymentHeating",
          "prepaymentUtilities",
          "householdSize");

  private final LeaseWriteService writes;
  private final LeaseWizardView view;

  LeaseWizardController(LeaseWriteService writes, LeaseWizardView view) {
    this.writes = writes;
    this.view = view;
  }

  /**
   * Starts the wizard, with the property preset (UC-04 step 1), or continues a stored draft.
   *
   * @param propertyId the property chosen before „Neuer Mietvertrag“
   * @param draft a stored draft to continue
   * @param step the step to show
   */
  @GetMapping(URL)
  String start(
      @RequestParam(required = false) Long propertyId,
      @RequestParam(required = false) Long draft,
      @RequestParam(defaultValue = "1") int step,
      Model model,
      RedirectAttributes redirect) {
    LeaseWizardForm form;
    if (draft != null) {
      LeaseDraft stored = writes.findDraft(draft).orElse(null);
      if (stored == null) {
        redirect.addFlashAttribute(
            "error", "Der Entwurf existiert nicht mehr oder ist bereits ein aktiver Vertrag.");
        return "redirect:" + URL;
      }
      Long property =
          stored.lease().propertyId() != null ? stored.lease().propertyId() : propertyId;
      form = LeaseWizardForm.of(stored, property);
    } else {
      form = new LeaseWizardForm();
      form.setPropertyId(propertyId == null ? null : propertyId.toString());
      form.setPropertyPreset(propertyId != null);
    }
    form.setStep(step);
    model.addAttribute("form", form);
    return render(form, null, model, List.of());
  }

  /**
   * Handles every button of the wizard. {@code action} is the button's value: {@code next}, {@code
   * back}, {@code goto:<step>}, {@code reload}, {@code addUnit}, {@code removeUnit:<row>}, {@code
   * take:<row>:<unit>}, {@code search}, {@code addParty:<person>}, {@code removeParty:<row>},
   * {@code saveDraft} or {@code create}.
   */
  @PostMapping(URL)
  String submit(
      @ModelAttribute("form") LeaseWizardForm form,
      BindingResult binding,
      @RequestParam(defaultValue = "next") String action,
      Model model,
      RedirectAttributes redirect) {
    String[] parts = action.split(":");
    switch (parts[0]) {
      case "back" -> form.setStep(form.getStep() - 1);
      case "goto" -> form.setStep(Math.min(number(parts, 1, form.getStep()), form.getStep()));
      case "reload", "search" -> {
        // shows the form again: units of the chosen property, or the persons found
      }
      case "addUnit" -> form.getUnits().add(new UnitRow());
      case "removeUnit" -> removeRow(form.getUnits(), number(parts, 1, -1));
      case "take" -> take(form, number(parts, 1, 0), parts.length > 2 ? parts[2] : null);
      case "addParty" -> addParty(form, parts.length > 1 ? parts[1] : null);
      case "removeParty" -> removeRow(form.getParties(), number(parts, 1, -1));
      case "saveDraft" -> {
        return saveDraft(form, binding, model, redirect);
      }
      case "create" -> {
        return create(form, binding, model);
      }
      default -> {
        return next(form, binding, model);
      }
    }
    return render(form, binding, model, List.of());
  }

  /** Confirmation after creating (UC-04 step 8): lease number, gross rent and €/m². */
  @GetMapping("/leases/{leaseId}/created")
  String created(@PathVariable long leaseId, Model model, RedirectAttributes redirect) {
    LeaseWizardView.Created created = view.created(leaseId).orElse(null);
    if (created == null) {
      redirect.addFlashAttribute("error", "Der Mietvertrag existiert nicht.");
      return "redirect:/leases";
    }
    model.addAttribute("created", created);
    return "lease/created";
  }

  private String next(LeaseWizardForm form, BindingResult binding, Model model) {
    int step = form.getStep();
    if (step >= LeaseWizardForm.LAST_STEP) {
      return render(form, binding, model, List.of());
    }
    LeaseData data = form.toData(binding, step, true);
    checkUnitsOfProperty(form, binding);
    List<String> warnings = List.of();
    if (!binding.hasErrors()) {
      try {
        warnings = writes.check(form.getDraftId(), data, step >= 3);
      } catch (BusinessException e) {
        reject(form, binding, e);
      }
    }
    if (!binding.hasErrors()) {
      form.setStep(step + 1);
    }
    return render(form, binding, model, warnings);
  }

  private String saveDraft(
      LeaseWizardForm form, BindingResult binding, Model model, RedirectAttributes redirect) {
    LeaseData data = form.toData(binding, LeaseWizardForm.LAST_STEP, false);
    if (data.leaseType() == null && !binding.hasFieldErrors("leaseType")) {
      binding.rejectValue("leaseType", "required", "Bitte die Vertragsart wählen.");
    }
    if (data.startDate() == null && !binding.hasFieldErrors("startDate")) {
      binding.rejectValue("startDate", "required", "Bitte den Mietbeginn angeben.");
    }
    checkUnitsOfProperty(form, binding);
    if (binding.hasErrors()) {
      return render(form, binding, model, List.of());
    }
    LeaseSaveResult saved;
    try {
      saved = writes.saveDraft(form.getDraftId(), form.getVersion(), data);
    } catch (BusinessException e) {
      reject(form, binding, e);
      return render(form, binding, model, List.of());
    } catch (OptimisticLockingFailureException e) {
      binding.reject("changed", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return render(form, binding, model, List.of());
    }
    redirect.addFlashAttribute(
        "success", "Entwurf " + saved.lease().leaseNumber() + " wurde gespeichert.");
    redirect.addFlashAttribute("warnings", saved.warnings());
    Long propertyId = form.propertyIdOrNull();
    return "redirect:"
        + URL
        + "?draft="
        + saved.lease().id()
        + "&step="
        + form.getStep()
        + (propertyId == null ? "" : "&propertyId=" + propertyId);
  }

  private String create(LeaseWizardForm form, BindingResult binding, Model model) {
    LeaseData data = form.toData(binding, LeaseWizardForm.LAST_STEP, true);
    checkUnitsOfProperty(form, binding);
    if (binding.hasErrors()) {
      form.setStep(firstStepWithError(binding));
      return render(form, binding, model, List.of());
    }
    LeaseSaveResult result;
    try {
      if (form.getDraftId() == null) {
        result = writes.create(data);
      } else {
        // Check everything first: saveDraft commits on its own, and a failing activation would
        // otherwise leave the stored draft changed.
        writes.check(form.getDraftId(), data, true);
        LeaseSaveResult draft = writes.saveDraft(form.getDraftId(), form.getVersion(), data);
        form.setVersion(draft.version());
        result = writes.activate(form.getDraftId(), draft.version());
      }
    } catch (BusinessException e) {
      reject(form, binding, e);
      form.setStep(firstStepWithError(binding));
      return render(form, binding, model, List.of());
    } catch (OptimisticLockingFailureException e) {
      binding.reject("changed", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return render(form, binding, model, List.of());
    }
    return "redirect:/leases/" + result.lease().id() + "/created";
  }

  /** BR-01: the wizard offers only units of the chosen property; reject any other. */
  private void checkUnitsOfProperty(LeaseWizardForm form, BindingResult binding) {
    Set<Long> allowed =
        view.unitOptions(form.propertyIdOrNull()).stream()
            .map(UnitOption::id)
            .collect(Collectors.toSet());
    List<UnitRow> rows = form.getUnits();
    for (int i = 0; i < rows.size(); i++) {
      Long unitId = LeaseWizardView.id(rows.get(i).getRentalUnitId());
      String field = "units[" + i + "].rentalUnitId";
      if (unitId != null && !allowed.contains(unitId) && !binding.hasFieldErrors(field)) {
        binding.rejectValue(
            field, "property", "Die Einheit gehört nicht zur gewählten Liegenschaft.");
      }
    }
  }

  /** An occupancy conflict belongs to the unit field (figure 9); other rules to the error box. */
  private static void reject(LeaseWizardForm form, BindingResult binding, BusinessException e) {
    if (e instanceof OccupancyConflictException conflict) {
      Set<Long> units =
          conflict.conflicts().stream()
              .map(OccupancyConflict::rentalUnitId)
              .collect(Collectors.toSet());
      boolean marked = false;
      List<UnitRow> rows = form.getUnits();
      for (int i = 0; i < rows.size(); i++) {
        Long unitId = LeaseWizardView.id(rows.get(i).getRentalUnitId());
        if (unitId != null && (units.contains(unitId) || units.isEmpty())) {
          binding.rejectValue(
              "units[" + i + "].rentalUnitId", OCCUPANCY_CODE, e.getMessage() + OCCUPANCY_HINT);
          marked = true;
        }
      }
      if (marked) {
        return;
      }
    }
    binding.reject("business", e.getMessage());
  }

  private static int firstStepWithError(BindingResult binding) {
    int step = LeaseWizardForm.LAST_STEP;
    for (FieldError error : binding.getFieldErrors()) {
      step = Math.min(step, stepOf(error.getField()));
    }
    return step;
  }

  private static int stepOf(String field) {
    if (field.startsWith("parties")) {
      return 2;
    }
    if (field.endsWith("additionalRent") || STEP_THREE_FIELDS.contains(field)) {
      return 3;
    }
    return 1;
  }

  private static void take(LeaseWizardForm form, int row, String unitId) {
    if (unitId == null || LeaseWizardView.id(unitId) == null) {
      return;
    }
    if (form.getUnits().isEmpty()) {
      form.getUnits().add(new UnitRow());
    }
    int index = row >= 0 && row < form.getUnits().size() ? row : 0;
    form.getUnits().get(index).setRentalUnitId(unitId);
  }

  private static void addParty(LeaseWizardForm form, String personId) {
    if (personId == null || LeaseWizardView.id(personId) == null) {
      return;
    }
    boolean hasMain =
        form.getParties().stream().anyMatch(p -> PartyRole.MAIN_TENANT.name().equals(p.getRole()));
    PartyRow row = new PartyRow();
    row.setPersonId(personId);
    row.setRole(hasMain ? PartyRole.CO_TENANT.name() : PartyRole.MAIN_TENANT.name());
    form.getParties().add(row);
    form.setPersonQuery(null);
  }

  private static void removeRow(List<?> rows, int index) {
    if (index >= 0 && index < rows.size()) {
      rows.remove(index);
    }
  }

  private static int number(String[] parts, int index, int fallback) {
    try {
      return parts.length > index ? Integer.parseInt(parts[index]) : fallback;
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private String render(
      LeaseWizardForm form, BindingResult binding, Model model, List<String> warnings) {
    if (form.getUnits().isEmpty()) {
      form.getUnits().add(new UnitRow());
    }
    Long propertyId = form.propertyIdOrNull();
    List<UnitOption> options = view.unitOptions(propertyId);
    Map<String, UnitOption> optionsById = new LinkedHashMap<>();
    options.forEach(o -> optionsById.put(String.valueOf(o.id()), o));
    model.addAttribute("properties", form.isPropertyPreset() ? List.of() : view.activeProperties());
    model.addAttribute("propertyLabel", view.propertyLabel(propertyId));
    model.addAttribute("unitOptions", options);
    model.addAttribute("unitsById", optionsById);
    model.addAttribute("noticeOptions", noticeOptions(form.getNoticePeriodMonths()));
    if (!model.containsAttribute("warnings") || !warnings.isEmpty()) {
      model.addAttribute("warnings", warnings);
    }
    model.addAttribute("errorMessages", errorMessages(binding));

    LocalDate start = form.startDateOrNull();
    LocalDate end = form.endDateOrNull();
    int focusRow = focusRow(form, binding);
    UnitOption focus =
        optionsById.get(
            String.valueOf(LeaseWizardView.id(form.getUnits().get(focusRow).getRentalUnitId())));
    boolean conflict =
        binding != null
            && binding.getFieldErrors("units[" + focusRow + "].rentalUnitId").stream()
                .anyMatch(e -> OCCUPANCY_CODE.equals(e.getCode()));
    model.addAttribute("focusRow", focusRow);
    if (form.getStep() == 1) {
      model.addAttribute("timeline", view.timeline(focus, start, end, conflict));
      model.addAttribute(
          "freeUnits",
          start == null || (end != null && end.isBefore(start))
              ? List.of()
              : view.freeUnits(
                  options, LeaseWizardView.chosenUnitIds(form.getUnits()), start, end));
      model.addAttribute("freeDate", start == null ? null : start.format(LeaseWizardView.DATE));
    }
    model.addAttribute("partyNames", view.partyNames(form.getParties()));
    model.addAttribute(
        "searchResults",
        form.getStep() == 2
            ? view.searchPersons(form.getPersonQuery(), form.getParties())
            : List.of());
    if (form.getStep() == LeaseWizardForm.LAST_STEP) {
      model.addAttribute("figures", figures(form, options));
      model.addAttribute("startLabel", start == null ? null : start.format(LeaseWizardView.DATE));
      model.addAttribute("endLabel", end == null ? null : end.format(LeaseWizardView.DATE));
    }
    return VIEW;
  }

  /** The unit row the side panels refer to: the first one with an occupancy conflict, else 0. */
  private static int focusRow(LeaseWizardForm form, BindingResult binding) {
    if (binding != null) {
      for (int i = 0; i < form.getUnits().size(); i++) {
        boolean conflict =
            binding.getFieldErrors("units[" + i + "].rentalUnitId").stream()
                .anyMatch(e -> OCCUPANCY_CODE.equals(e.getCode()));
        if (conflict) {
          return i;
        }
      }
    }
    return 0;
  }

  private static LeaseWizardView.Figures figures(LeaseWizardForm form, List<UnitOption> options) {
    LeaseData data =
        form.toData(new BeanPropertyBindingResult(form, "form"), LeaseWizardForm.LAST_STEP, false);
    Map<Long, BigDecimal> shares = new HashMap<>();
    List<Money> additional = new ArrayList<>();
    for (LeaseUnitData unit : data.leaseUnits()) {
      shares.merge(
          unit.rentalUnitId(),
          unit.share() == null ? BigDecimal.ONE : unit.share(),
          BigDecimal::add);
      additional.add(unit.additionalRent());
    }
    Money base = data.conditions() == null ? null : data.conditions().baseRent();
    List<Money> prepayments =
        data.conditions() == null
            ? List.of()
            : List.copyOf(data.conditions().prepayments().values());
    return LeaseWizardView.figures(base, additional, prepayments, shares, options);
  }

  /** The months offered for the notice period; a stored other value stays selectable. */
  private static List<Integer> noticeOptions(String current) {
    List<Integer> options = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 9, 12));
    Long value = LeaseWizardView.id(current);
    if (value != null && value <= Integer.MAX_VALUE && !options.contains(value.intValue())) {
      options.add(value.intValue());
      options.sort(Integer::compare);
    }
    return options;
  }

  /** The messages of the error box: the short text for an occupancy conflict (figure 9). */
  private static List<String> errorMessages(BindingResult binding) {
    if (binding == null) {
      return List.of();
    }
    List<String> messages = new ArrayList<>();
    for (ObjectError error : binding.getAllErrors()) {
      String message =
          OCCUPANCY_CODE.equals(error.getCode()) ? OCCUPANCY_SHORT : error.getDefaultMessage();
      if (!messages.contains(message)) {
        messages.add(message);
      }
    }
    return messages;
  }
}
