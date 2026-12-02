package de.immomaster.reporting;

/**
 * The arrears cannot be determined yet because the ledger does not provide them (its stub until
 * #15). Callers show a hint instead of the list.
 */
public class ArrearsUnavailableException extends RuntimeException {

  /**
   * Creates the exception.
   *
   * @param cause why the ledger cannot answer
   */
  public ArrearsUnavailableException(Throwable cause) {
    super("Arrears unavailable: " + cause.getMessage(), cause);
  }
}
