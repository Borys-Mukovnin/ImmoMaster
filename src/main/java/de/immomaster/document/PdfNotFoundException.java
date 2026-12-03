package de.immomaster.document;

/** A stored PDF does not exist (any more) at the given path. */
public class PdfNotFoundException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public PdfNotFoundException(String path) {
    super("No stored PDF at " + path);
  }
}
