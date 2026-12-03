package de.immomaster.lease;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;

/**
 * The deposit of a residential lease exceeds the limit of BR-05 / E-22 and no reason was given. The
 * form shows the message at the reason field; with a reason the deposit is saved.
 */
public class DepositAboveLimitException extends BusinessException {

  private final transient Money limit;

  public DepositAboveLimitException(String message, Money limit) {
    super(message);
    this.limit = limit;
  }

  /** The highest deposit that needs no reason. */
  public Money limit() {
    return limit;
  }
}
