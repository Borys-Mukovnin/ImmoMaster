package de.immomaster.costs.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.DegreeDayTable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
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
   * Shows the table of a validity year (default: the newest one), or an empty form for a new year
   * prefilled with the values of the newest table.
   */
  @GetMapping("/costs/degree-days")
  String show(@RequestParam(required = false) Integer year, Model model) {
    List<Integer> years = degreeDays.validFromYears();
    Integer selected = year != null ? year : (years.isEmpty() ? null : years.getLast());
    DegreeDayForm form = new DegreeDayForm();
    if (selected != null) {
      form.setValidFromYear(selected);
      degreeDays
          .table(selected)
          .or(() ->
              years.isEmpty() ? java.util.Optional.empty() : degreeDays.table(years.getLast()))
          .ifPresent(table ->
              form.setPerMille(
                  new ArrayList<>(table.perMille().stream().map(DegreeDayForm::plain).toList())));
    }
    return render(model, years, form, selected != null && years.contains(selected));
  }

  /** Saves the table of a validity year. */
  @PostMapping("/costs/degree-days")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String save(
      @ModelAttribute("form") DegreeDayForm form, Model model, RedirectAttributes redirect) {
    if (form.getValidFromYear() == null) {
      model.addAttribute("error", "Bitte das Gültigkeitsjahr angeben.");
      return render(model, degreeDays.validFromYears(), form, false);
    }
    try {
      degreeDays.saveTable(form.getValidFromYear(), form.getPerMille());
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(
          model,
          degreeDays.validFromYears(),
          form,
          degreeDays.validFromYears().contains(form.getValidFromYear()));
    }
    redirect.addFlashAttribute(
        "success", "Gradtagtabelle ab " + form.getValidFromYear() + " gespeichert.");
    return "redirect:/costs/degree-days?year=" + form.getValidFromYear();
  }

  private static String render(
      Model model, List<Integer> years, DegreeDayForm form, boolean saved) {
    model.addAttribute("years", years);
    model.addAttribute("form", form);
    model.addAttribute("months", MONTHS);
    model.addAttribute("saved", saved);
    model.addAttribute("total", form.total());
    return VIEW;
  }

  /** Form-backing object: validity year and 12 monthly values. */
  public static class DegreeDayForm {

    private Integer validFromYear;
    private List<BigDecimal> perMille = new ArrayList<>(Collections.nCopies(12, null));

    public Integer getValidFromYear() {
      return validFromYear;
    }

    public void setValidFromYear(Integer validFromYear) {
      this.validFromYear = validFromYear;
    }

    public List<BigDecimal> getPerMille() {
      return perMille;
    }

    public void setPerMille(List<BigDecimal> perMille) {
      this.perMille = perMille;
    }

    /** Sum of the entered values, shown below the table; null values count as 0. */
    BigDecimal total() {
      return plain(
          perMille.stream().filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    /**
     * Removes trailing zeros for display without scientific notation: 170.000 → 170, 13.500 → 13.5
     * (stripTrailingZeros alone would turn 1000 into 1E+3).
     */
    static BigDecimal plain(BigDecimal value) {
      if (value == null) {
        return null;
      }
      BigDecimal stripped = value.stripTrailingZeros();
      return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    /** Whether the sum is exactly 1,000 (BR-07). */
    public boolean isComplete() {
      return total().compareTo(DegreeDayTable.TOTAL) == 0;
    }
  }
}
