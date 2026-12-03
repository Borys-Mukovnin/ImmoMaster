package de.immomaster.settlement.web;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.document.PdfRenderer;
import de.immomaster.settlement.SettlementOverview;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementResultService;
import de.immomaster.settlement.SettlementService;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.HashMap;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.server.ResponseStatusException;

/**
 * The verification report (Prüfbericht) of a calculated settlement period as PDF (F-44): the result
 * overview of figure 6 with control totals, the overview per property, the result per party and
 * what blocks the release. Read-only, so management may download it too.
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementReportController {

  private final SettlementService settlements;
  private final SettlementResultService results;
  private final WizardFrame frame;
  private final ResultOverviewView view;
  private final PdfRenderer pdf;
  private final ApplicationEventPublisher events;

  SettlementReportController(
      SettlementService settlements,
      SettlementResultService results,
      WizardFrame frame,
      ResultOverviewView view,
      PdfRenderer pdf,
      ApplicationEventPublisher events) {
    this.settlements = settlements;
    this.results = results;
    this.frame = frame;
    this.view = view;
    this.pdf = pdf;
    this.events = events;
  }

  /**
   * F-44: renders the verification report of the current calculation.
   *
   * @throws ResponseStatusException 404 if the period does not exist or has no results yet
   */
  @GetMapping("/settlements/{periodId}/report.pdf")
  ResponseEntity<byte[]> report(@PathVariable long periodId, Principal principal) {
    SettlementPeriodSummary period =
        settlements
            .findPeriod(periodId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    SettlementOverview overview =
        results
            .overview(periodId)
            .orElseThrow(() ->
                new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Die Periode ist noch nicht berechnet."));
    String propertyName = frame.propertyName(period.propertyId());

    Map<String, Object> model = new HashMap<>();
    model.put("title", "Prüfbericht Betriebskostenabrechnung " + period.year());
    model.put("propertyName", propertyName);
    model.put(
        "periodRange",
        WizardFrame.GERMAN_DATE.format(period.period().start())
            + " – "
            + WizardFrame.GERMAN_DATE.format(period.period().end()));
    model.put("statusLabel", WizardFrame.STATUS_LABELS.get(period.status()));
    model.put("releaseNumber", period.releaseNumber());
    model.put("createdOn", WizardFrame.GERMAN_DATE.format(frame.today()));
    model.put("overview", view.summary(period, overview));
    model.put("parties", view.parties(period, overview));
    byte[] content = pdf.render("settlement/pdf/report", model);

    // F-81: exports of financial data are logged with user and time.
    events.publishEvent(
        AuditEvent.of("EXPORT_CREATED", "SettlementReport", periodId, principal.getName())
            .withDetails(
                Map.of(
                    "propertyId", Long.toString(period.propertyId()),
                    "year", Integer.toString(period.year()))));
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(fileName(period.year(), propertyName), StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(content);
  }

  /** "Prüfbericht 2025 Fachinformatikerstraße 31.pdf", without characters Windows forbids. */
  static String fileName(int year, String propertyName) {
    String safe = propertyName.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").strip();
    return "Prüfbericht " + year + (safe.isEmpty() ? "" : " " + safe) + ".pdf";
  }
}
