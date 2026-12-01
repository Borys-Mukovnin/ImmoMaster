package de.immomaster.common.error;

import jakarta.persistence.OptimisticLockException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

/**
 * Fallback error handling for all controllers: business rule violations and concurrent changes
 * (F-85) are shown on a German error page ({@code templates/common/error.html}) instead of a 500
 * page. Other exceptions keep Spring Boot's default handling ({@code templates/error/*}).
 */
@ControllerAdvice
public class GlobalExceptionHandler {

  /** Message shown when another user saved the record in the meantime (F-85, T-25). */
  public static final String OPTIMISTIC_LOCK_MESSAGE =
      "Der Datensatz wurde zwischenzeitlich von einem anderen Benutzer geändert. Ihre Änderung "
          + "wurde nicht gespeichert. Bitte laden Sie die Seite neu und wiederholen Sie die "
          + "Änderung.";

  static final String VIEW = "common/error";

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  /**
   * Shows the message of a violated business rule.
   *
   * @param ex the exception
   * @return the error page with status 422
   */
  @ExceptionHandler(BusinessException.class)
  public ModelAndView handleBusinessException(BusinessException ex) {
    log.debug("Business rule violated: {}", ex.getMessage());
    return errorPage(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage());
  }

  /**
   * Rejects a save because another user changed the record in the meantime (F-85).
   *
   * @param ex the optimistic locking failure
   * @return the error page with status 409
   */
  @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class})
  public ModelAndView handleOptimisticLock(Exception ex) {
    log.info("Concurrent modification rejected: {}", ex.getMessage());
    return errorPage(HttpStatus.CONFLICT, OPTIMISTIC_LOCK_MESSAGE);
  }

  private static ModelAndView errorPage(HttpStatus status, String message) {
    ModelAndView mav = new ModelAndView(VIEW);
    mav.setStatus(status);
    mav.addObject("message", message);
    return mav;
  }
}
