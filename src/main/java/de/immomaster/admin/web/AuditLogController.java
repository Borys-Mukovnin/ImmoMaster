package de.immomaster.admin.web;

import de.immomaster.admin.internal.audit.AuditLogQuery;
import de.immomaster.admin.internal.audit.AuditLogQuery.AuditLogFilter;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Audit log page for administrators (F-81, E-13): who did what and when. */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class AuditLogController {

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss").withZone(AuditLogQuery.ZONE);

  /**
   * German labels of the known actions (UI text is German); unknown actions from other modules are
   * shown with their code until a label is added here.
   */
  static final Map<String, String> ACTION_LABELS =
      Map.of(
          "LOGIN_SUCCESS", "Anmeldung",
          "LOGIN_FAILURE", "Anmeldung fehlgeschlagen",
          "ACCOUNT_LOCKED", "Konto gesperrt",
          "LOGOUT", "Abmeldung",
          "RETENTION_PURGE", "Löschung nach Aufbewahrungsfrist",
          "DELETION_RUN_EXECUTED", "Löschlauf ausgeführt",
          "SETTLEMENT_RELEASED", "Abrechnung freigegeben",
          "EXPORT_CREATED", "Export erstellt");

  private final AuditLogQuery query;

  AuditLogController(AuditLogQuery query) {
    this.query = query;
  }

  @GetMapping("/admin/audit")
  String list(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) Long user,
      @RequestParam(required = false) String action,
      @RequestParam(defaultValue = "0") int page,
      Model model) {
    AuditLogFilter filter = new AuditLogFilter(from, to, user, action);
    model.addAttribute("filter", filter);
    model.addAttribute("users", query.users());
    model.addAttribute("actions", query.actions());
    model.addAttribute("time", TIME);
    model.addAttribute("actionLabels", ACTION_LABELS);
    if (from != null && to != null && from.isAfter(to)) {
      model.addAttribute("error", "Das Startdatum darf nicht nach dem Enddatum liegen.");
      return "admin/audit";
    }
    model.addAttribute("result", query.find(filter, page));
    return "admin/audit";
  }
}
