package de.immomaster.settlement;

/**
 * The calculation run of a settlement period (F-42, F-43, UC-10 step 4): pre-check, collect the
 * inputs from the other modules, run the engine, store the results.
 */
public interface SettlementCalculationService {

  /**
   * Calculates a period and stores its results: one party settlement per lease with usage in the
   * period (usage period and days, cost share, prepayments paid and due, balance) and one line per
   * party and cost line (units, total units, unrounded share). Previous results of the period are
   * replaced. The period becomes CALCULATED; whether it can be released depends on the control
   * totals (R-13), which are recorded with it.
   *
   * @param periodId the period
   * @param expectedVersion the version the user started from (F-85)
   * @return the period after the run and the problems that block its release
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is released or closed, or the pre-check has errors or unconfirmed warnings
   *     (F-41)
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     period in the meantime
   */
  SettlementRunResult calculate(long periodId, long expectedVersion);
}
