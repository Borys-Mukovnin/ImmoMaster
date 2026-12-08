package de.immomaster.admin.web;

import de.immomaster.admin.internal.csvimport.CsvImportResult;
import de.immomaster.admin.internal.csvimport.CsvImportService;
import de.immomaster.admin.internal.csvimport.UploadedFiles;
import de.immomaster.common.error.BusinessException;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.Principal;
import org.springframework.boot.servlet.autoconfigure.MultipartProperties;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * CSV import for administrators (F-83, UC-13, S-04): upload the files, see the dry run with the
 * error log (Datei, Zeile, Spalte, Ursache), then import all files or none.
 *
 * <p>The files contain personal data. Between the dry run and the import they are kept only in the
 * user's session, and removed after the import or on cancellation; they are never stored or logged.
 */
@Controller
@PreAuthorize("hasRole('ADMIN')")
class CsvImportController {

  /** Session attribute holding the checked upload until it is imported or discarded. */
  static final String UPLOAD = CsvImportController.class.getName() + ".upload";

  private static final String VIEW = "admin/import";

  private final CsvImportService imports;
  private final MultipartProperties multipart;

  CsvImportController(CsvImportService imports, MultipartProperties multipart) {
    this.imports = imports;
    this.multipart = multipart;
  }

  /**
   * The upload page; after an upload above the multipart limit ({@link ImportUploadSizeFilter}) it
   * says which limit was exceeded.
   */
  @GetMapping("/admin/import")
  String show(
      @RequestParam(name = ImportUploadSizeFilter.TOO_LARGE, required = false) String tooLarge,
      HttpSession session,
      Model model) {
    // reloading the page starts over; a checked upload is not kept for later
    session.removeAttribute(UPLOAD);
    if (ImportUploadSizeFilter.FILE.equals(tooLarge)) {
      model.addAttribute(
          "error",
          "Die Datei ist zu groß (max. "
              + size(multipart.getMaxFileSize())
              + " pro Datei). Es wurde nichts geprüft oder importiert.");
    } else if (ImportUploadSizeFilter.REQUEST.equals(tooLarge)) {
      model.addAttribute(
          "error",
          "Die Dateien sind zusammen zu groß (max. "
              + size(multipart.getMaxRequestSize())
              + " je Upload). Es wurde nichts geprüft oder importiert.");
    }
    return VIEW;
  }

  /** A limit like "1 MB" or "512 KB". */
  static String size(DataSize limit) {
    long bytes = limit.toBytes();
    if (bytes >= DataSize.ofMegabytes(1).toBytes()
        && bytes % DataSize.ofMegabytes(1).toBytes() == 0) {
      return limit.toMegabytes() + " MB";
    }
    if (bytes >= DataSize.ofKilobytes(1).toBytes()
        && bytes % DataSize.ofKilobytes(1).toBytes() == 0) {
      return limit.toKilobytes() + " KB";
    }
    return bytes + " Bytes";
  }

  /** UC-13 steps 1–3: upload and dry run. */
  @PostMapping("/admin/import/check")
  String check(
      @RequestParam(name = "properties", required = false) MultipartFile properties,
      @RequestParam(name = "rentalUnits", required = false) MultipartFile rentalUnits,
      @RequestParam(name = "persons", required = false) MultipartFile persons,
      @RequestParam(name = "leases", required = false) MultipartFile leases,
      @RequestParam(name = "conditions", required = false) MultipartFile conditions,
      HttpSession session,
      Model model) {
    session.removeAttribute(UPLOAD);
    UploadedFiles files =
        new UploadedFiles(
            bytes(properties),
            bytes(rentalUnits),
            bytes(persons),
            bytes(leases),
            bytes(conditions));
    try {
      CsvImportResult result = imports.dryRun(files);
      if (result.valid()) {
        session.setAttribute(UPLOAD, files);
      }
      model.addAttribute("result", result);
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage());
    } catch (OptimisticLockingFailureException e) {
      model.addAttribute(
          "error",
          "Daten wurden während der Prüfung von jemand anderem geändert. Bitte die Dateien erneut"
              + " prüfen.");
    } catch (DataIntegrityViolationException e) {
      // a value the row checks let through but the database rejects; the cause may hold personal
      // data, so it is neither shown nor logged
      model.addAttribute(
          "error",
          "Die Prüfung konnte nicht abgeschlossen werden, weil die Datenbank einen Wert abgelehnt hat"
              + " (z. B. einen zu langen Text oder zu großen Betrag). Es wurde nichts importiert."
              + " Bitte die Dateien prüfen und erneut hochladen.");
    }
    return VIEW;
  }

  /** UC-13 step 4: import all files of the checked upload, after checking them again. */
  @PostMapping("/admin/import")
  String importFiles(
      HttpSession session, Principal principal, Model model, RedirectAttributes redirect) {
    UploadedFiles files = (UploadedFiles) session.getAttribute(UPLOAD);
    session.removeAttribute(UPLOAD);
    if (files == null) {
      redirect.addFlashAttribute(
          "error", "Es liegt keine geprüfte Datei vor. Bitte die Dateien erneut hochladen.");
      return "redirect:/admin/import";
    }
    try {
      CsvImportResult result = imports.importFiles(files, principal.getName());
      model.addAttribute("result", result);
      if (result.imported()) {
        model.addAttribute("success", "Import abgeschlossen. Alle Dateien wurden übernommen.");
      } else {
        model.addAttribute(
            "error",
            "Bei der erneuten Prüfung wurden Fehler gefunden. Es wurde nichts importiert.");
      }
    } catch (BusinessException e) {
      model.addAttribute("error", e.getMessage() + " Es wurde nichts importiert.");
    } catch (OptimisticLockingFailureException | DataIntegrityViolationException e) {
      // e.g. a concurrent import created the same property code or person number
      model.addAttribute(
          "error",
          "Daten wurden während des Imports von jemand anderem geändert. Es wurde nichts"
              + " importiert. Bitte die Dateien erneut prüfen.");
    }
    return VIEW;
  }

  /** UC-13: the administrator discards the checked upload. */
  @PostMapping("/admin/import/cancel")
  String cancel(HttpSession session, RedirectAttributes redirect) {
    session.removeAttribute(UPLOAD);
    redirect.addFlashAttribute("success", "Import abgebrochen. Die Dateien wurden verworfen.");
    return "redirect:/admin/import";
  }

  private static byte[] bytes(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      return null;
    }
    try {
      return file.getBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
