package de.immomaster.lease.web;

import static de.immomaster.lease.web.OccupancyController.GERMAN_DATE;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.PartyChangeService;
import de.immomaster.lease.PartyRole;
import de.immomaster.lease.internal.LeaseVersionQuery;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Page to change the parties of an active lease (F-12): add a person from a day on, or set the last
 * day of a party. ADMIN and CLERK only (3.3.1); everybody sees the parties on the detail page.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
class LeasePartyController {

  private static final String VIEW = "lease/parties";
  private static final String INVALID_DATE = "Bitte ein gültiges Datum angeben, z. B. 01.11.2025.";
  private static final int MAX_SEARCH_RESULTS = 20;
  private static final String END_INPUT = "endInput";

  private final LeaseService leases;
  private final PartyChangeService changes;
  private final LeaseVersionQuery versions;
  private final PersonService persons;

  LeasePartyController(
      LeaseService leases,
      PartyChangeService changes,
      LeaseVersionQuery versions,
      PersonService persons) {
    this.leases = leases;
    this.changes = changes;
    this.versions = versions;
    this.persons = persons;
  }

  /**
   * A party in the table. {@code validTo} is the recorded end or, after an error, what the user
   * entered ({@code rejected}); empty in an open-ended lease without an end.
   */
  record PartyRow(
      long personId,
      String name,
      String role,
      LocalDate validFrom,
      String from,
      String validTo,
      boolean rejected) {}

  /** The end entered for one party, kept when an error is shown. */
  private record EndInput(long personId, LocalDate validFrom, String validTo) {

    boolean isFor(LeasePartySummary party) {
      return party.personId() == personId && party.validFrom().equals(validFrom);
    }
  }

  /** The input of the "add" form, kept when an error is shown. */
  record NewParty(String q, Long personId, String role, String validFrom) {}

  /** Shows the parties and the form; {@code q} searches the person to add. */
  @GetMapping("/leases/{leaseId}/parties")
  String show(@PathVariable long leaseId, @RequestParam(defaultValue = "") String q, Model model) {
    LeaseSummary lease = changeable(leaseId);
    NewParty form = new NewParty(q, null, PartyRole.CO_TENANT.name(), null);
    return render(model, lease, versions.versionOf(leaseId), form);
  }

  /** Adds a party. */
  @PostMapping("/leases/{leaseId}/parties")
  String add(
      @PathVariable long leaseId,
      @RequestParam long version,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(required = false) Long personId,
      @RequestParam(required = false) String role,
      @RequestParam(required = false) String validFrom,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = changeable(leaseId);
    NewParty form = new NewParty(q, personId, role, validFrom);
    LocalDate day = ConditionChangeForm.date(validFrom);
    if (day == null && validFrom != null && !validFrom.isBlank()) {
      model.addAttribute("error", INVALID_DATE);
      return render(model, lease, version, form);
    }
    return save(
        model,
        redirect,
        lease,
        version,
        form,
        () -> changes.addParty(leaseId, version, new LeasePartyData(personId, role(role)), day),
        "Vertragspartei ab " + (day == null ? "" : day.format(GERMAN_DATE)) + " erfasst.");
  }

  /** Sets, corrects or removes (empty) the last day of a party. */
  @PostMapping("/leases/{leaseId}/parties/end")
  String changeEnd(
      @PathVariable long leaseId,
      @RequestParam long version,
      @RequestParam long personId,
      @RequestParam String validFrom,
      @RequestParam(required = false) String validTo,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = changeable(leaseId);
    NewParty form = new NewParty("", null, PartyRole.CO_TENANT.name(), null);
    LocalDate start = ConditionChangeForm.date(validFrom);
    LocalDate end = ConditionChangeForm.date(validTo);
    if (start != null) {
      model.addAttribute(END_INPUT, new EndInput(personId, start, validTo));
    }
    if (start == null || (end == null && validTo != null && !validTo.isBlank())) {
      model.addAttribute("error", INVALID_DATE);
      return render(model, lease, version, form);
    }
    return save(
        model,
        redirect,
        lease,
        version,
        form,
        () -> changes.changePartyEnd(leaseId, version, personId, start, end),
        end == null
            ? "Das Ende der Vertragspartei ist entfernt."
            : "Die Vertragspartei endet am " + end.format(GERMAN_DATE) + ".");
  }

  /** Removes a party that was entered by mistake. */
  @PostMapping("/leases/{leaseId}/parties/remove")
  String remove(
      @PathVariable long leaseId,
      @RequestParam long version,
      @RequestParam long personId,
      @RequestParam String validFrom,
      Model model,
      RedirectAttributes redirect) {
    LeaseSummary lease = changeable(leaseId);
    NewParty form = new NewParty("", null, PartyRole.CO_TENANT.name(), null);
    LocalDate start = ConditionChangeForm.date(validFrom);
    if (start == null) {
      model.addAttribute("error", INVALID_DATE);
      return render(model, lease, version, form);
    }
    return save(
        model,
        redirect,
        lease,
        version,
        form,
        () -> changes.removeParty(leaseId, version, personId, start),
        "Die Vertragspartei ist entfernt.");
  }

  private interface Change {
    LeaseSaveResult run();
  }

  /** Back to the lease after saving; on an error this page again with the submitted version. */
  private String save(
      Model model,
      RedirectAttributes redirect,
      LeaseSummary lease,
      long version,
      NewParty form,
      Change change,
      String success) {
    LeaseSaveResult result;
    try {
      result = change.run();
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
      model.addAttribute("reload", true);
      return render(model, lease, version, form);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
      return render(model, lease, version, form);
    }
    redirect.addFlashAttribute("success", success);
    redirect.addFlashAttribute("warnings", result.warnings());
    return "redirect:/leases/" + lease.id();
  }

  private String render(Model model, LeaseSummary lease, long version, NewParty form) {
    List<LeasePartySummary> parties = leases.partiesOf(lease.id());
    EndInput input = (EndInput) model.getAttribute(END_INPUT);
    Map<Long, String> names =
        persons.findByIds(parties.stream().map(LeasePartySummary::personId).toList()).stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));
    model.addAttribute("lease", lease);
    model.addAttribute("term", LeaseDetailController.period(lease.term()));
    model.addAttribute("version", version);
    model.addAttribute("form", form);
    model.addAttribute("roles", LeaseDetailController.ROLE_LABELS);
    model.addAttribute("parties", parties.stream().map(p -> row(p, names, input)).toList());
    model.addAttribute("found", persons.search(form.q(), MAX_SEARCH_RESULTS));
    return VIEW;
  }

  private static PartyRow row(LeasePartySummary party, Map<Long, String> names, EndInput input) {
    boolean rejected = input != null && input.isFor(party);
    String storedEnd = party.validTo() == null ? null : party.validTo().toString();
    return new PartyRow(
        party.personId(),
        names.getOrDefault(party.personId(), "Person " + party.personId()),
        LeaseDetailController.ROLE_LABELS.get(party.role()),
        party.validFrom(),
        party.validFrom().format(GERMAN_DATE),
        rejected ? input.validTo() : storedEnd,
        rejected);
  }

  /** Drafts are changed in the wizard (F-10). */
  private LeaseSummary changeable(long leaseId) {
    return leases
        .findById(leaseId)
        .filter(l -> !l.draft())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
  }

  private static PartyRole role(String value) {
    for (PartyRole role : PartyRole.values()) {
      if (role.name().equals(value)) {
        return role;
      }
    }
    return null;
  }
}
