package de.immomaster.settlement.web;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.document.PdfFile;
import de.immomaster.document.PdfNotFoundException;
import de.immomaster.document.PdfRenderer;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.settlement.SettlementLetter;
import de.immomaster.settlement.SettlementLetterService;
import de.immomaster.settlement.SettlementLetterStatus;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import de.immomaster.settlement.SettlementStatus;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
 * Settlement wizard step 6 "Schreiben" (UC-10, F-45): the parties of a released period with their
 * letters, creating them for all parties (batch) or one party, and downloading them as PDF or ZIP.
 * Once all letters exist the period can be closed as sent (F-40). Management can only download
 * letters that exist. Letters of anonymized tenants are for administrators only (3.7).
 */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SettlementLettersController {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String CONCURRENT =
      "Die Schreiben wurden gerade von jemand anderem erstellt. Bitte die Seite neu laden.";
  private static final String CHANGED =
      "Die Abrechnungsperiode wurde inzwischen geändert. Bitte die Seite prüfen und erneut"
          + " versuchen.";
  private static final String FILE_MISSING =
      "Die gespeicherte PDF-Datei des Schreibens fehlt. Bitte die Verwaltung informieren.";

  private final WizardFrame frame;
  private final SettlementLetterService letters;
  private final PdfRenderer pdf;
  private final SettlementService settlements;
  private final PropertyService properties;

  SettlementLettersController(
      WizardFrame frame,
      SettlementLetterService letters,
      PdfRenderer pdf,
      SettlementService settlements,
      PropertyService properties) {
    this.frame = frame;
    this.letters = letters;
    this.pdf = pdf;
    this.settlements = settlements;
    this.properties = properties;
  }

  @GetMapping("/settlements/{periodId}/letters")
  String show(@PathVariable long periodId, HttpServletRequest request, Model model) {
    SettlementPeriodSummary period = frame.add(model, periodId, 6);
    boolean admin = request.isUserInRole("ADMIN");
    List<Row> rows = letters.letters(periodId).stream().map(s -> Row.of(s, admin)).toList();
    model.addAttribute("released", period.status().isLocked());
    model.addAttribute("closed", period.status() == SettlementStatus.CLOSED);
    model.addAttribute("rows", rows);
    model.addAttribute("missing", rows.stream().filter(r -> !r.current()).count());
    model.addAttribute("anyLocked", rows.stream().anyMatch(r -> r.current() && !r.downloadable()));
    model.addAttribute("anyLetter", rows.stream().anyMatch(Row::downloadable));
    return "settlement/letters";
  }

  /** F-45 batch run: creates the missing letters of all parties. */
  @PostMapping("/settlements/{periodId}/letters")
  @PreAuthorize(WRITE_ROLES)
  String createAll(@PathVariable long periodId, RedirectAttributes redirect) {
    try {
      int created = letters.createLetters(periodId);
      redirect.addFlashAttribute(
          "success",
          created == 0
              ? "Alle Schreiben sind bereits erstellt."
              : created + " Schreiben erstellt.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", CONCURRENT);
    }
    return redirectTo(periodId);
  }

  /** F-45 single run: creates the letter of one party. */
  @PostMapping("/settlements/{periodId}/letters/{leaseId}")
  @PreAuthorize(WRITE_ROLES)
  String createOne(
      @PathVariable long periodId, @PathVariable long leaseId, RedirectAttributes redirect) {
    try {
      redirect.addFlashAttribute(
          "success",
          letters.createLetter(periodId, leaseId)
              ? "Schreiben erstellt."
              : "Das Schreiben ist bereits erstellt.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", CONCURRENT);
    }
    return redirectTo(periodId);
  }

  /** F-40: the letters are sent, so the period moves from RELEASED to CLOSED. */
  @PostMapping("/settlements/{periodId}/letters/sent")
  @PreAuthorize(WRITE_ROLES)
  String markSent(
      @PathVariable long periodId, @RequestParam long version, RedirectAttributes redirect) {
    try {
      letters.markSent(periodId, version);
      redirect.addFlashAttribute(
          "success", "Abrechnung abgeschlossen. Die Schreiben sind als versendet vermerkt.");
    } catch (BusinessException e) {
      redirect.addFlashAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      redirect.addFlashAttribute("error", CHANGED);
    }
    return redirectTo(periodId);
  }

  @GetMapping("/settlements/{periodId}/letters/{leaseId}.pdf")
  ResponseEntity<byte[]> download(
      @PathVariable long periodId, @PathVariable long leaseId, Principal principal) {
    SettlementLetter letter;
    try {
      letter = letters.download(periodId, leaseId, principal.getName());
    } catch (BusinessException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
    } catch (PdfNotFoundException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, FILE_MISSING);
    }
    return file(letter.fileName(), MediaType.APPLICATION_PDF, letter.content());
  }

  /** S-03: all letters of the period in one ZIP archive. */
  @GetMapping("/settlements/{periodId}/letters.zip")
  ResponseEntity<byte[]> downloadAll(@PathVariable long periodId, Principal principal) {
    SettlementPeriodSummary period =
        settlements
            .findPeriod(periodId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    List<SettlementLetter> all;
    try {
      all = letters.downloadAll(periodId, principal.getName());
    } catch (BusinessException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, e.getMessage());
    } catch (PdfNotFoundException e) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, FILE_MISSING);
    }
    byte[] zip = pdf.zip(all.stream().map(l -> new PdfFile(l.fileName(), l.content())).toList());
    String property =
        properties
            .findById(period.propertyId())
            .map(PropertySummary::name)
            .orElse("")
            .replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_")
            .strip();
    String name =
        "Betriebskostenabrechnungen "
            + period.year()
            + (property.isEmpty() ? "" : " " + property)
            + ".zip";
    return file(name, MediaType.parseMediaType("application/zip"), zip);
  }

  private static ResponseEntity<byte[]> file(String name, MediaType type, byte[] content) {
    return ResponseEntity.ok()
        .contentType(type)
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment()
                .filename(name, StandardCharsets.UTF_8)
                .build()
                .toString())
        .body(content);
  }

  private static String redirectTo(long periodId) {
    return "redirect:/settlements/" + periodId + "/letters";
  }

  /** A party row of step 6. */
  record Row(
      long leaseId,
      String leaseNumber,
      String recipient,
      String units,
      String result,
      boolean additionalPayment,
      String letter,
      boolean current,
      boolean downloadable) {

    static Row of(SettlementLetterStatus s, boolean admin) {
      Money balance = s.balance();
      String label =
          balance.isPositive() ? "Guthaben" : balance.isNegative() ? "Nachzahlung" : "Ausgeglichen";
      String state;
      if (s.current()) {
        state = "Version " + s.letterVersion();
      } else if (s.letterVersion() != null) {
        state = "veraltet (Version " + s.letterVersion() + ")";
      } else {
        state = "noch nicht erstellt";
      }
      if (s.archived() && s.current()) {
        state += ", im Archiv (nur Administrator)";
      }
      return new Row(
          s.leaseId(),
          s.leaseNumber(),
          s.recipient(),
          s.units(),
          balance.isZero() ? label : label + " " + balance.abs().format(),
          balance.isNegative(),
          state,
          s.current(),
          s.current() && (admin || !s.archived()));
    }
  }
}
