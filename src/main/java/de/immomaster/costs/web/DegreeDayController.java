package de.immomaster.costs.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.DegreeDayTable;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Degree-day table page (F-37, BR-07). Everyone logged in may read; ADMIN and CLERK may edit (spec
 * 3.3.1: MANAGEMENT reads only). The service enforces the same rule.
 */
@Controller
class DegreeDayController {

  static final String VIEW = "costs/degree-days";

  static final List<String> MONTHS =
      List.of(
          "Januar",
          "Februar",
          "März",
          "April",
          "Mai",
          "Juni",
          "Juli",
          "August",
          "September",
          "Oktober",
          "November",
          "Dezember");

  private final DegreeDayService degreeDays;

  DegreeDayController(DegreeDayService degreeDays) {
    this.degreeDays = degreeDays;
  }

  /**
   * Shows the table of a validity year (default: the newest one). For a year without its own table,
   * editors get a form prefilled with the table that applies to that year (its predecessor) or,
   * before the first table, the oldest one; readers see the table that applies.
   */
  @GetMapping("/costs/degree-days")
  String show(@RequestParam(required = false) String year, Authentication user, Model model) {
    List<Integer> years = degreeDays.validFromYears();
    Integer requested = parseYear(year);
    if (year != null && !year.isBlank() && requested == null) {
      model.addAttribute("error", "Bitte ein gültiges Jahr angeben.");
    }
    Integer selected = requested != null ? requested : (years.isEmpty() ? null : years.getLast());
    DegreeDayForm form = new DegreeDayForm();
    boolean stored = selected != null && years.contains(selected);
    if (selected != null) {
      Optional<DegreeDayTable> source =
          stored ? degreeDays.table(selected) : applyingOrOldest(selected, years);
      if (stored || canEdit(user)) {
        form.setValidFromYear(selected);
      } else {
        source.ifPresent(t -> form.setValidFromYear(t.validFromYear()));
        source.ifPresent(t -> model.addAttribute("appliesFrom", t.validFromYear()));
        model.addAttribute("requestedYear", selected);
      }
      source.ifPresent(table -> form.setPerMille(new ArrayList<>(table.perMille())));
      form.setVersion(stored ? degreeDays.tableVersion(selected).orElse(null) : null);
    }
    return render(model, years, form, stored);
  }

  /** Saves the table of a validity year. */
  @PostMapping("/costs/degree-days")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String save(
      @ModelAttribute("form") DegreeDayForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    List<Integer> years = degreeDays.validFromYears();
    if (binding.hasErrors()) {
      model.addAttribute("error", "Bitte nur gültige Zahlen eingeben (Dezimaltrennzeichen Punkt).");
      return render(model, years, form, false);
    }
    if (form.getValidFromYear() == null) {
      model.addAttribute("error", "Bitte das Gültigkeitsjahr angeben.");
      return render(model, years, form, false);
    }
    try {
      degreeDays.saveTable(form.getValidFromYear(), form.getPerMille(), form.getVersion());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, years, form, years.contains(form.getValidFromYear()));
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      return render(model, years, form, years.contains(form.getValidFromYear()));
    }
    redirect.addFlashAttribute(
        "success", "Gradtagtabelle ab " + form.getValidFromYear() + " gespeichert.");
    return "redirect:/costs/degree-days?year=" + form.getValidFromYear();
  }

  private Optional<DegreeDayTable> applyingOrOldest(int year, List<Integer> years) {
    return degreeDays
        .tableFor(year)
        .or(() -> years.isEmpty() ? Optional.empty() : degreeDays.table(years.getFirst()));
  }

  private static boolean canEdit(Authentication user) {
    return user != null
        && user.getAuthorities().stream()
            .anyMatch(a ->
                a.getAuthority().equals("ROLE_ADMIN") || a.getAuthority().equals("ROLE_CLERK"));
  }

  private static Integer parseYear(String year) {
    if (year == null || year.isBlank()) {
      return null;
    }
    try {
      return Integer.valueOf(year.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String render(
      Model model, List<Integer> years, DegreeDayForm form, boolean saved) {
    model.addAttribute("years", years);
    model.addAttribute("form", form);
    model.addAttribute("months", MONTHS);
    model.addAttribute("saved", saved);
    model.addAttribute("total", german(form.total()));
    model.addAttribute(
        "display", form.getPerMille().stream().map(DegreeDayController::german).toList());
    return VIEW;
  }

  /** German number format for read-only output: 1.000, 13,5 (inputs keep the dot). */
  static String german(BigDecimal value) {
    if (value == null) {
      return "–";
    }
    DecimalFormat format =
        new DecimalFormat("#,##0.###", DecimalFormatSymbols.getInstance(Locale.GERMANY));
    return format.format(value);
  }

  /**
   * Form-backing object: validity year, 12 monthly values and the version the user started from.
   */
  public static class DegreeDayForm {

    private Integer validFromYear;
    private Long version;
    private List<BigDecimal> perMille = new ArrayList<>(Collections.nCopies(12, null));

    public Integer getValidFromYear() {
      return validFromYear;
    }

    public void setValidFromYear(Integer validFromYear) {
      this.validFromYear = validFromYear;
    }

    public Long getVersion() {
      return version;
    }

    public void setVersion(Long version) {
      this.version = version;
    }

    public List<BigDecimal> getPerMille() {
      return perMille;
    }

    /**
     * Sets the values, normalized for the number inputs: 170.000 → 170 (no scientific notation).
     *
     * @param perMille the 12 values
     */
    public void setPerMille(List<BigDecimal> perMille) {
      this.perMille = new ArrayList<>(perMille.stream().map(DegreeDayForm::plain).toList());
    }

    /** Sum of the entered values; null values count as 0. */
    BigDecimal total() {
      return plain(
          perMille.stream().filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /** Whether the sum is exactly 1,000 (BR-07). */
    public boolean isComplete() {
      return total().compareTo(DegreeDayTable.TOTAL) == 0;
    }

    static BigDecimal plain(BigDecimal value) {
      if (value == null) {
        return null;
      }
      BigDecimal stripped = value.stripTrailingZeros();
      return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
  }
}
