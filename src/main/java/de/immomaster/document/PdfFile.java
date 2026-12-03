package de.immomaster.document;

import java.util.Objects;

/**
 * A finished PDF with the name it gets in a download or ZIP archive.
 *
 * @param fileName name including ".pdf", without a path
 * @param content the PDF bytes
 */
public record PdfFile(String fileName, byte[] content) {

  public PdfFile {
    Objects.requireNonNull(content, "content");
    if (fileName == null || fileName.isBlank()) {
      throw new IllegalArgumentException("fileName must not be blank");
    }
    if (fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")) {
      throw new IllegalArgumentException("fileName must not contain a path: " + fileName);
    }
  }
}
