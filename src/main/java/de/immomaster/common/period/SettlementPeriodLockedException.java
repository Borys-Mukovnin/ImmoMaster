package de.immomaster.common.period;

import de.immomaster.common.error.BusinessException;

/** A change would affect a released settlement period (F-46). */
public class SettlementPeriodLockedException extends BusinessException {

  private static final long serialVersionUID = 1L;

  /** Creates the exception with the standard German message. */
  public SettlementPeriodLockedException() {
    super(
        "Der Zeitraum ist durch eine freigegebene Abrechnung gesperrt. Änderungen sind nur nach "
            + "Wiedereröffnung der Abrechnung möglich.");
  }
}
