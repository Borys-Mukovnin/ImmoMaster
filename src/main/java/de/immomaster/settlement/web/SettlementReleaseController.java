package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.settlement.PartyResult;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementStatus;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
 * Settlement wizard step 5 "Freigeben" (UC-10): release after a confirmation dialog, which locks
 * the period and books the balances into the ledger (F-46, F-25). The release is blocked while the
 * control totals are violated (UC-10 4b). An administrator can reopen a released period with a
 * reason (UC-10 5a). Read-only for management.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementReleaseController {

  private static final DateTimeFormatter RELEASED_AT =
      DateTimeFormatter.ofPattern("dd.MM.yyyy 'um' HH:mm 'Uhr'")
          .withZone(ZoneId.of("Europe/Berlin"));
  private static final String LOCK_MESSAGE =
      "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und erneut"
          + " versuchen.";

  private final WizardFrame frame;
  private final SettlementReleaseService release;
  private final SettlementResultService results;

  SettlementReleaseController(
      WizardFrame frame, SettlementReleaseService release, SettlementResultService results) {
    this.frame = frame;
    this.release = release;
    this.results = results;
  }

  @GetMapping("/settlements/{periodId}/release")
  String show(@PathVariable long periodId, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 5);
    ReleaseSummary result = results.overview(periodId).map(ReleaseSummary::of).orElse(null);
    model.addAttribute("result", result);
    model.addAttribute("paymentTermDays", SettlementReleaseService.PAYMENT_TERM_DAYS);
    model.addAttribute("locked", period.status().isLocked());
    model.addAttribute("calculated", period.status() == SettlementStatus.CALCULATED);
    model.addAttribute(
        "canRelease",
        period.status() == SettlementStatus.CALCULATED
            && period.controlTotalsPassed()
            && result != null);
    model.addAttribute(
        "releaseInfo",
        period.releasedAt() == null
            ? null
            : "Freigabe Nr. "
                + period.releaseNumber()
                + " am "
                + RELEASED_AT.format(period.releasedAt())
                + (period.releasedBy() == null ? "" : " durch " + period.releasedBy())
                + ".");
    return "settlement/release";
  }

  /** F-46, F-25: releases the period and books the balances (UC-10 step 5). */
  @PostMapping("/settlements/{periodId}/release")
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  String release(
      @PathVariable long periodId, @RequestParam long version, RedirectAttributes redirect) {
    try {
      int number = release.release(periodId, version);
      redirect.addFlashAttribute(
          "success",
          "Abrechnung freigegeben (Freigabe Nr. "
              + number
              + "). Die Ergebnisse sind ins Mietkonto gebucht.");
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", LOCK_MESSAGE);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/settlements/" + periodId + "/release";
  }

  /** F-46, UC-10 5a: an administrator reopens a released period with a reason. */
  @PostMapping("/settlements/{periodId}/reopen")
  @PreAuthorize("hasRole('ADMIN')")
  String reopen(
      @PathVariable long periodId,
      @RequestParam(required = false) String reason,
      @RequestParam long version,
      RedirectAttributes redirect) {
    try {
      release.reopen(periodId, reason == null ? "" : reason.strip(), version);
      redirect.addFlashAttribute(
          "success", "Periode wieder geöffnet. Bitte neu berechnen und erneut freigeben.");
      return "redirect:/settlements/" + periodId + "/calculation";
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", LOCK_MESSAGE);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return "redirect:/settlements/" + periodId + "/release";
  }

  /** What the release books (F-25): totals and the number of credits and additional payments. */
  record ReleaseSummary(
      String costs,
      String prepayments,
      String balance,
      int parties,
      int credits,
      String creditTotal,
      int additionalPayments,
      String additionalPaymentTotal,
      String roundingDifference,
      List<String> problems) {

    static ReleaseSummary of(SettlementOverview o) {
      List<Money> credits =
          o.parties().stream().map(PartyResult::balance).filter(Money::isPositive).toList();
      List<Money> payments =
          o.parties().stream()
              .map(PartyResult::balance)
              .filter(Money::isNegative)
              .map(Money::abs)
              .toList();
      return new ReleaseSummary(
          o.tenantCostShare().format(),
          o.prepaymentsPaid().format(),
          o.balance().format(),
          o.parties().size(),
          credits.size(),
          Money.sum(credits).format(),
          payments.size(),
          Money.sum(payments).format(),
          ResultOverviewView.roundingDifferenceText(o),
          o.problems());
    }
  }
}
