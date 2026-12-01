package de.immomaster.common.error;

/**
 * A violated business rule whose message is shown to the user as is, so it must be German UI text
 * (e.g. "Die Belegung überschneidet sich mit einem bestehenden Vertrag."). Modules subclass it for
 * their own rules (e.g. {@code OccupancyConflictException}).
 *
 * <p>Controllers that re-render a form catch it themselves; otherwise {@link
 * GlobalExceptionHandler} shows the message on an error page.
 */
public class BusinessException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message German message for the user
   */
  public BusinessException(String message) {
    super(message);
  }

  /**
   * Creates the exception with a cause.
   *
   * @param message German message for the user
   * @param cause the underlying error
   */
  public BusinessException(String message, Throwable cause) {
    super(message, cause);
  }
}
