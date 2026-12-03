package de.immomaster.lease.web;

import static de.immomaster.lease.web.OccupancyController.GERMAN_DATE;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseStatus;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.TerminatingParty;
import de.immomaster.lease.TerminationData;
import de.immomaster.lease.TerminationProposal;
import de.immomaster.lease.TerminationService;
import de.immomaster.lease.internal.LeaseVersionQuery;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Form „Kündigung erfassen“ (F-13, UC-06): received on, terminated by and the end date, which the
 * system proposes by § 573c BGB and the user may change. ADMIN and CLERK only.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
class LeaseTerminationController {

  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  static final Map<TerminatingParty, String> PARTY_LABELS =
      Map.of(TerminatingParty.TENANT, "Mieter", TerminatingParty.LANDLORD, "Vermieter");

  private final LeaseService leases;
  private final TerminationService terminations;
  private final LeaseVersionQuery versions;
  private final Clock clock;

  LeaseTerminationController(
      LeaseService leases,
      TerminationService terminations,
      LeaseVersionQuery versions,
      ObjectProvider<Clock> clock) {
    this.leases = leases;
    this.terminations = terminations;
    this.versions = versions;
    this.clock = clock.getIfAvailable(() -> Clock.system(BERLIN));
  }

  @GetMapping("/leases/{leaseId}/termination")
  String show(@PathVariable long leaseId, Model model) {
    LeaseSummary lease = terminable(leaseId);
    TerminationForm form =
        TerminationForm.of(
            versions.versionOf(leaseId), terminations.terminationOf(leaseId).orElse(null));
    if (form.getReceivedOn() == null) {
      form.setReceivedOn(LocalDate.now(clock).toString());
    }
    return render(model, lease, form);
  }

  /**
   * Proposes the end date ({@code action=propose}) or saves the termination. An empty end date is
   * saved as the proposal.
   */
  @PostMapping("/leases/{leaseId}/termination")
  String save(
      @PathVariable long leaseId,
      @RequestParam(defaultValue = "save") String action,
      @ModelAttribute("form") TerminationForm form,
      BindingResult binding,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = terminable(leaseId);
    LocalDate receivedOn = form.receivedOnDate(binding);
    TerminatingParty party = form.party(binding);
    boolean propose = "propose".equals(action);
    // the end date is replaced by the proposal, so a wrong one must not block it
    LocalDate endDate = propose ? null : form.endDateValue(binding);
    if (binding.hasErrors()) {
      model.addAttribute("error", "Bitte die markierten Felder prüfen.");
      return render(model, lease, form);
    }
    TerminationProposal proposal = terminations.proposeEndDate(leaseId, receivedOn, party);
    if (propose) {
      form.setEndDate(proposal.endDate().toString());
      model.addAttribute("proposal", proposalText(proposal, receivedOn));
      return render(model, lease, form);
    }
    LocalDate end = endDate == null ? proposal.endDate() : endDate;
    LeaseSaveResult result;
    try {
      result =
          terminations.terminate(
              leaseId, form.getVersion(), new TerminationData(receivedOn, party, end));
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return render(model, lease, form);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, lease, form);
    }
    redirect.addFlashAttribute(
        "success", "Kündigung erfasst. Der Vertrag endet am " + end.format(GERMAN_DATE) + ".");
    if (!result.warnings().isEmpty()) {
      redirect.addFlashAttribute("warnings", result.warnings());
    }
    return "redirect:/leases/" + leaseId;
  }

  /** E.g. "Zugang 05.04.2027 nach dem 3. Werktag (03.04.2027): Vertragsende 31.07.2027." */
  static String proposalText(TerminationProposal proposal, LocalDate receivedOn) {
    String timely =
        receivedOn.isAfter(proposal.thirdWorkingDay())
            ? "nach dem 3. Werktag"
            : "bis zum 3. Werktag";
    String extension =
        proposal.extensionMonths() == 0
            ? ""
            : ", Frist für den Vermieter um "
                + proposal.extensionMonths()
                + " Monate verlängert ("
                + (proposal.extensionMonths() == 6 ? "8" : "5")
                + " Jahre Mietdauer)";
    return "Vorschlag nach § 573c BGB: Zugang am "
        + receivedOn.format(GERMAN_DATE)
        + " "
        + timely
        + " ("
        + proposal.thirdWorkingDay().format(GERMAN_DATE)
        + ")"
        + extension
        + ". Vertragsende "
        + proposal.endDate().format(GERMAN_DATE)
        + ".";
  }

  private String render(Model model, LeaseSummary lease, TerminationForm form) {
    model.addAttribute("lease", lease);
    model.addAttribute("leaseType", LeaseDetailController.LEASE_TYPE_LABELS.get(lease.leaseType()));
    model.addAttribute("term", LeaseDetailController.period(lease.term()));
    model.addAttribute("form", form);
    Map<String, String> parties = new LinkedHashMap<>();
    for (TerminatingParty party : TerminatingParty.values()) {
      parties.put(party.name(), PARTY_LABELS.get(party));
    }
    model.addAttribute("parties", parties);
    return "lease/termination";
  }

  /** Drafts are changed in the wizard, anonymized leases not at all. */
  private LeaseSummary terminable(long leaseId) {
    LeaseSummary lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    LeaseStatus status =
        terminations.statusOf(leaseId, LocalDate.now(clock)).orElse(LeaseStatus.DRAFT);
    if (status == LeaseStatus.DRAFT || status == LeaseStatus.ANONYMIZED) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    return lease;
  }
}
