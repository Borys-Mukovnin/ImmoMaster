package de.immomaster.admin.web;

import de.immomaster.admin.internal.deletion.DeletionDecisionService;
import de.immomaster.admin.internal.deletion.DeletionPostponement;
import de.immomaster.admin.internal.deletion.DeletionPostponementService;
import de.immomaster.admin.internal.deletion.DeletionProposal;
import de.immomaster.admin.internal.deletion.DeletionProposalQuery;
import de.immomaster.admin.internal.deletion.DeletionRun;
import de.immomaster.admin.internal.deletion.DeletionRunService;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.error.GlobalExceptionHandler;
import java.security.Principal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Deletion runs for administrators (F-82, UC-15): the former tenants who are due for anonymization,
 * and the past runs.
 */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class DeletionRunController {

  static final int PAGE_SIZE = 25;

  private static final String REDIRECT = "redirect:/admin/deletions";
  private static final String NOTHING_ANONYMIZED = "Es wurde nichts anonymisiert.";
  private static final Logger log = LoggerFactory.getLogger(DeletionRunController.class);

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Berlin"));

  private final DeletionRunService runs;
  private final DeletionDecisionService decisions;
  private final DeletionProposalQuery proposals;
  private final DeletionPostponementService postponements;
  private final ZoneId zone;

  DeletionRunController(
      DeletionRunService runs,
      DeletionDecisionService decisions,
      DeletionProposalQuery proposals,
      DeletionPostponementService postponements,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this.runs = runs;
    this.decisions = decisions;
    this.proposals = proposals;
    this.postponements = postponements;
    this.zone = ZoneId.of(zone);
  }

  /** A past run in the history table. */
  record HistoryRow(
      String detectedAt, String status, int proposed, int affected, String decidedAt, String user) {

    static HistoryRow of(DeletionRun run) {
      return new HistoryRow(
          TIME.format(run.getDetectedAt()),
          statusLabel(run),
          run.getProposedCount(),
          run.getAffectedCount(),
          format(run.getConfirmedAt()),
          run.getConfirmedBy());
    }

    private static String format(Instant instant) {
      return instant == null ? null : TIME.format(instant);
    }

    private static String statusLabel(DeletionRun run) {
      return switch (run.getStatus()) {
        case PROPOSED -> "Vorgeschlagen";
        case CONFIRMED -> "Bestätigt";
        case EXECUTED -> "Ausgeführt";
        case CANCELLED ->
            run.getConfirmedBy() == null ? "Entfallen (niemand mehr fällig)" : "Verworfen";
      };
    }
  }

  /** Shows the open run (25 persons per page) and the history. */
  @GetMapping("/admin/deletions")
  String list(@RequestParam(defaultValue = "0") int page, Model model) {
    int chosenPage = Math.max(0, page);
    Optional<DeletionRun> open = runs.openRun();
    List<DeletionProposal> all = open.map(DeletionRun::getProposals).orElse(List.of());
    model.addAttribute("runId", open.map(DeletionRun::getId).orElse(null));
    model.addAttribute("version", open.map(DeletionRun::getVersion).orElse(null));
    model.addAttribute("detectedAt", open.map(r -> TIME.format(r.getDetectedAt())).orElse(null));
    // All rows, not only this page: the confirmation covers the whole list, so the administrator
    // must learn about hints on other pages too.
    List<DeletionProposalQuery.Row> rows = proposals.rows(all);
    model.addAttribute(
        "toCheck", rows.stream().filter(DeletionProposalQuery.Row::needsCheck).count());
    model.addAttribute(
        "rows", rows.stream().skip((long) chosenPage * PAGE_SIZE).limit(PAGE_SIZE).toList());
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PAGE_SIZE);
    model.addAttribute("total", all.size());
    model.addAttribute("postponed", postponements.active());
    model.addAttribute("maxReasonLength", DeletionPostponement.MAX_REASON_LENGTH);
    model.addAttribute("tomorrow", LocalDate.now(zone).plusDays(1));
    model.addAttribute("history", runs.history().stream().map(HistoryRow::of).toList());
    model.addAttribute("date", DATE);
    return "admin/deletions";
  }

  /** "Jetzt prüfen": the same detection as the monthly job. */
  @PostMapping("/admin/deletions/detect")
  String detect(Principal principal, RedirectAttributes redirect) {
    try {
      int due = runs.detect(principal.getName());
      redirect.addFlashAttribute(
          "success",
          switch (due) {
            case 0 -> "Geprüft: Zurzeit ist niemand fällig.";
            case 1 -> "Geprüft: 1 Person ist fällig.";
            default -> "Geprüft: " + due + " Personen sind fällig.";
          });
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    }
    return REDIRECT;
  }

  /**
   * "Alle bestätigen" ({@code scope=all}) or "Ausgewählte bestätigen": anonymizes the persons and
   * their leases, all or none. Persons not selected stay on the list.
   */
  @PostMapping("/admin/deletions/{runId}/confirm")
  String confirm(
      @PathVariable long runId,
      @RequestParam long version,
      @RequestParam(defaultValue = "all") String scope,
      @RequestParam(required = false) List<Long> personIds,
      Principal principal,
      RedirectAttributes redirect) {
    // An empty value arrives as null.
    Set<Long> selected =
        "selected".equals(scope)
            ? (personIds == null
                ? Set.of()
                : personIds.stream().filter(Objects::nonNull).collect(Collectors.toSet()))
            : null;
    try {
      redirect.addFlashAttribute(
          "success", message(decisions.confirm(runId, version, selected, principal.getName())));
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage() + " " + NOTHING_ANONYMIZED);
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    } catch (RuntimeException e) {
      // Whatever went wrong in one of the modules, the transaction was rolled back as a whole.
      log.error("Deletion run {} failed and was rolled back", runId, e);
      redirect.addFlashAttribute(
          "error", "Der Löschlauf ist fehlgeschlagen. " + NOTHING_ANONYMIZED);
    }
    return REDIRECT;
  }

  /** "Verwerfen": closes the run without anonymizing anyone. */
  @PostMapping("/admin/deletions/{runId}/cancel")
  String cancel(
      @PathVariable long runId,
      @RequestParam long version,
      Principal principal,
      RedirectAttributes redirect) {
    try {
      decisions.cancel(runId, version, principal.getName());
      redirect.addFlashAttribute("success", "Vorschlagsliste verworfen. " + NOTHING_ANONYMIZED);
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return REDIRECT;
  }

  /** "Zurückstellen": keeps a person off the list until a follow-up date (UC-15). */
  @PostMapping("/admin/deletions/{runId}/postpone")
  String postpone(
      @PathVariable long runId,
      @RequestParam long version,
      @RequestParam long personId,
      @RequestParam(required = false) String reason,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate followUp,
      Principal principal,
      RedirectAttributes redirect) {
    try {
      postponements.postpone(runId, version, personId, reason, followUp, principal.getName());
      redirect.addFlashAttribute(
          "success",
          "Zurückgestellt bis "
              + DATE.format(followUp)
              + ". Ab dann wird die Person wieder vorgeschlagen, wenn sie noch fällig ist.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return REDIRECT;
  }

  /** "Zurückstellung beenden": the next check proposes the person again if still due. */
  @PostMapping("/admin/deletions/postponements/{id}/end")
  String endPostponement(
      @PathVariable long id,
      @RequestParam long version,
      Principal principal,
      RedirectAttributes redirect) {
    try {
      postponements.end(id, version, principal.getName());
      redirect.addFlashAttribute(
          "success",
          "Zurückstellung beendet. Bei der nächsten Prüfung wird die Person wieder vorgeschlagen,"
              + " wenn sie fällig ist.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE);
    }
    return REDIRECT;
  }

  private static String message(DeletionDecisionService.Result result) {
    String done =
        "Löschlauf ausgeführt: "
            + count(result.persons(), "Person", "Personen")
            + " und "
            + count(result.leases(), "Vertrag", "Verträge")
            + " anonymisiert.";
    if (result.skipped() > 0) {
      done +=
          " Übersprungen, weil nicht mehr fällig: "
              + count(result.skipped(), "Person", "Personen")
              + ".";
    }
    if (result.remaining() > 0) {
      done +=
          " Noch auf der Vorschlagsliste: " + count(result.remaining(), "Person", "Personen") + ".";
    }
    return done;
  }

  private static String count(int number, String one, String many) {
    return number + " " + (number == 1 ? one : many);
  }
}
