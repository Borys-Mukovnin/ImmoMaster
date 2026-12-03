package de.immomaster.document;

/** A document could not be created. This is a technical error, not a wrong input of the user. */
public class PdfRenderingException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public PdfRenderingException(String message, Throwable cause) {
    super(message, cause);
  }
}
