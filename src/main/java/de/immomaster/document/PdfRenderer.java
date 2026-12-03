package de.immomaster.document;

import java.util.List;
import java.util.Map;

/**
 * Turns Thymeleaf templates of any module into PDF documents (F-44, F-45, S-03).
 *
 * <p>The calling module owns the content, e.g. {@code templates/settlement/pdf/letter.html}; this
 * module owns the paper: A4, embedded font, page numbers and the DIN 5008 letter frame. Templates
 * build on {@code templates/document/letter.html} (letters) or {@code
 * templates/document/report.html} (reports), which explain their parameters.
 *
 * <p>Templates are rendered outside a web request: links with {@code @{...}} and request data are
 * not available, and images must be embedded as {@code data:} URIs. The locale is German.
 */
public interface PdfRenderer {

  /**
   * Renders one document as PDF/A-2b.
   *
   * @param templateName Thymeleaf template, e.g. {@code "settlement/pdf/letter"}
   * @param model variables of the template
   * @return the PDF bytes
   * @throws PdfRenderingException if the template or the PDF generation fails
   */
  byte[] render(String templateName, Map<String, Object> model);

  /**
   * Packs several documents into one ZIP archive, e.g. all letters of a settlement period (S-03).
   *
   * @param files the documents in the order they should have in the archive
   * @return the ZIP bytes
   * @throws IllegalArgumentException if the list is empty or two documents have the same name
   */
  byte[] zip(List<PdfFile> files);
}
