package de.immomaster.document;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A finished PDF with the name it gets in a download or ZIP archive.
 *
 * @param fileName name ending in ".pdf", without a path and without characters that Windows does
 *     not allow in file names
 * @param content the PDF bytes
 */
public record PdfFile(String fileName, byte[] content) {

  private static final Pattern FORBIDDEN = Pattern.compile("[<>:\"/\\\\|?*\\p{Cntrl}]");

  public PdfFile {
    Objects.requireNonNull(content, "content");
    // The messages don't quote the name: it may contain the name of a tenant and end up in the log.
    if (fileName == null || !fileName.toLowerCase(Locale.ROOT).matches(".*\\S.*\\.pdf")) {
      throw new IllegalArgumentException("fileName must be a name that ends in .pdf");
    }
    if (FORBIDDEN.matcher(fileName).find()) {
      throw new IllegalArgumentException("fileName contains a path or a forbidden character");
    }
  }
}
