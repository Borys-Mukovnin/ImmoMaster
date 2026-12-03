package de.immomaster.settlement.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.settlement.SettlementStatus;
import java.util.Map;
import java.util.Set;

/**
 * The allowed status transitions of a settlement period (F-40, spec 2.3.3). Every service that
 * changes a period's status goes through {@link #change}; RELEASED is entered only through {@link
 * SettlementPeriod#markReleased}, after {@link #require} has checked the transition.
 *
 * <p>Allowed: OPEN → CALCULATED (engine ran), CALCULATED → OPEN (input data changed), CALCULATED →
 * RELEASED, RELEASED → CLOSED (letters sent), and the reopening RELEASED → OPEN or CLOSED → OPEN by
 * an administrator with a reason (F-46, UC-10 5a; decision
 * 2026-12-03-settlement-release-and-reopen).
 */
final class PeriodStatusTransitions {

  private static final Map<SettlementStatus, Set<SettlementStatus>> ALLOWED =
      Map.of(
          SettlementStatus.OPEN, Set.of(SettlementStatus.CALCULATED),
          SettlementStatus.CALCULATED, Set.of(SettlementStatus.OPEN, SettlementStatus.RELEASED),
          SettlementStatus.RELEASED, Set.of(SettlementStatus.CLOSED, SettlementStatus.OPEN),
          SettlementStatus.CLOSED, Set.of(SettlementStatus.OPEN));

  private PeriodStatusTransitions() {}

  /**
   * Returns whether a period may move from one status to another.
   *
   * @param from the current status
   * @param to the new status
   * @return true if the transition is allowed
   */
  static boolean isAllowed(SettlementStatus from, SettlementStatus to) {
    return ALLOWED.get(from).contains(to);
  }

  /**
   * Rejects a transition that is not allowed.
   *
   * @param from the current status
   * @param to the new status
   * @throws BusinessException with a German message if the transition is not allowed
   */
  static void require(SettlementStatus from, SettlementStatus to) {
    if (!isAllowed(from, to)) {
      throw new BusinessException(
          "Der Status der Abrechnungsperiode kann nicht von „"
              + germanName(from)
              + "“ auf „"
              + germanName(to)
              + "“ geändert werden.");
    }
  }

  /**
   * Changes the status of a period after checking the transition.
   *
   * @param period the period
   * @param to the new status, not RELEASED (use {@link SettlementPeriod#markReleased})
   * @throws BusinessException with a German message if the transition is not allowed
   * @throws IllegalArgumentException for RELEASED, before the transition is checked
   */
  static void change(SettlementPeriod period, SettlementStatus to) {
    if (to == SettlementStatus.RELEASED) {
      throw new IllegalArgumentException("Use SettlementPeriod.markReleased to release a period");
    }
    require(period.getStatus(), to);
    period.setStatus(to);
  }

  /**
   * Returns the German name of a status as used in the spec and the UI.
   *
   * @param status the status
   * @return e.g. "Offen"
   */
  static String germanName(SettlementStatus status) {
    return switch (status) {
      case OPEN -> "Offen";
      case CALCULATED -> "Berechnet";
      case RELEASED -> "Freigegeben";
      case CLOSED -> "Abgeschlossen";
    };
  }
}
