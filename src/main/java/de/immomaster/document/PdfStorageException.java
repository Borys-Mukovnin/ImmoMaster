package de.immomaster.document;

/** The PDF volume could not be written or read. This is a technical error, not a user error. */
public class PdfStorageException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public PdfStorageException(String message, Throwable cause) {
    super(message, cause);
  }
}
