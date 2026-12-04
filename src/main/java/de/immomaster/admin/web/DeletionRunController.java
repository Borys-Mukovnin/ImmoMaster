package de.immomaster.admin.web;

import de.immomaster.admin.internal.deletion.DeletionProposal;
import de.immomaster.admin.internal.deletion.DeletionProposalQuery;
import de.immomaster.admin.internal.deletion.DeletionRun;
import de.immomaster.admin.internal.deletion.DeletionRunService;
import de.immomaster.common.error.BusinessException;
import java.security.Principal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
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

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.of("Europe/Berlin"));

  private final DeletionRunService runs;
  private final DeletionProposalQuery proposals;

  DeletionRunController(DeletionRunService runs, DeletionProposalQuery proposals) {
    this.runs = runs;
    this.proposals = proposals;
  }

  /** A past run in the history table. */
  record HistoryRow(
      String detectedAt, String status, int proposed, int affected, String decidedAt, String user) {

    static HistoryRow of(DeletionRun run) {
      return new HistoryRow(
          TIME.format(run.getDetectedAt()),
          statusLabel(run),
          run.getProposals().size(),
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
    model.addAttribute("detectedAt", open.map(r -> TIME.format(r.getDetectedAt())).orElse(null));
    model.addAttribute(
        "rows",
        proposals.rows(all.stream().skip((long) chosenPage * PAGE_SIZE).limit(PAGE_SIZE).toList()));
    model.addAttribute("page", chosenPage);
    model.addAttribute("pageSize", PAGE_SIZE);
    model.addAttribute("total", all.size());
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
    return "redirect:/admin/deletions";
  }
}
