package de.immomaster.settlement.web;

import de.immomaster.common.error.BusinessException;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import de.immomaster.settlement.PrecheckStatus;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementRunResult;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Settlement wizard step 4 "Berechnen" (UC-10, figure 6): pre-check with direct links (F-41, 4a),
 * confirming warnings, the calculation run (F-42) and the result overview with control totals per
 * property and per party (F-44, R-13). Read-only for management.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementCalculationController {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final WizardFrame frame;
  private final PrecheckService precheck;
  private final SettlementCalculationService calculation;
  private final SettlementResultService results;
  private final ResultOverviewView view;

  SettlementCalculationController(
      WizardFrame frame,
      PrecheckService precheck,
      SettlementCalculationService calculation,
      SettlementResultService results,
      ResultOverviewView view) {
    this.frame = frame;
    this.precheck = precheck;
    this.calculation = calculation;
    this.results = results;
    this.view = view;
  }

  @GetMapping("/settlements/{periodId}/calculation")
  String show(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 4);
    PrecheckResult check = precheck.precheck(periodId);
    model.addAttribute("checks", check.items().stream().map(i -> CheckRow.of(i, check)).toList());
    model.addAttribute("canCalculate", check.canCalculate());
    model.addAttribute("hasWarnings", !check.warnings().isEmpty());
    model.addAttribute("locked", period.status().isLocked());
    SettlementOverview overview = results.overview(periodId).orElse(null);
    model.addAttribute("overview", overview == null ? null : view.summary(period, overview));
    model.addAttribute("parties", overview == null ? List.of() : view.parties(period, overview));
    return "settlement/calculation";
  }

  /** F-41: stores the confirmed warnings; unchecked ones are no longer confirmed. */
  @PostMapping("/settlements/{periodId}/precheck")
  @PreAuthorize(WRITE_ROLES)
  String confirm(
      @PathVariable long periodId,
      @RequestParam(name = "warning", required = false) List<String> warnings,
      RedirectAttributes redirect) {
    try {
      precheck.confirmWarnings(periodId, warnings == null ? List.of() : warnings);
      redirect.addFlashAttribute("success", "Bestätigung der Hinweise gespeichert.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return redirectTo(periodId);
  }

  /** F-42: runs the calculation; the problems that block the release are shown as warnings. */
  @PostMapping("/settlements/{periodId}/calculation")
  @PreAuthorize(WRITE_ROLES)
  String calculate(
      @PathVariable long periodId, @RequestParam long version, RedirectAttributes redirect) {
    try {
      SettlementRunResult run = calculation.calculate(periodId, version);
      redirect.addFlashAttribute(
          "success",
          "Berechnung abgeschlossen: " + run.partyCount() + " Mietparteien abgerechnet.");
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute(
          "error",
          "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und erneut"
              + " berechnen.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return redirectTo(periodId);
  }

  private static String redirectTo(long periodId) {
    return "redirect:/settlements/" + periodId + "/calculation";
  }

  /** A pre-check line (F-41) with its link (4a) and whether a warning is confirmed. */
  record CheckRow(
      String check, String status, String message, String link, String key, boolean confirmed) {

    static CheckRow of(PrecheckItem item, PrecheckResult result) {
      String status =
          switch (item.status()) {
            case OK -> "OK";
            case WARNING -> "Hinweis";
            case ERROR -> "Fehler";
          };
      return new CheckRow(
          item.check().label(),
          status,
          item.message(),
          item.correctionLink(),
          item.status() == PrecheckStatus.WARNING ? item.key() : null,
          result.confirmedWarnings().contains(item.key()));
    }
  }
}
