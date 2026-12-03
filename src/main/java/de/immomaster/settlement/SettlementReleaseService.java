package de.immomaster.settlement;

/**
 * Release and reopening of a settlement period (F-46, F-25, UC-10 steps 5 and 5a).
 *
 * <p>A release locks the period (BR-08: no changes with effect in it, see {@link
 * de.immomaster.common.period.SettlementLock}), freezes its results and books each party's balance
 * into the ledger. An administrator can reopen a released or closed period with a reason; it is
 * then OPEN again, its results are discarded, and the next release books only the difference and
 * gets the next release number (the letters get a new version). Rules not fixed by the spec are in
 * decision {@code docs/decisions/2026-12-03-settlement-release-and-reopen.md}.
 */
public interface SettlementReleaseService {

  /** Days from the release to the due date of the booked balances (decision rule 3). */
  int PAYMENT_TERM_DAYS = 30;

  /**
   * Releases a calculated period: status RELEASED, release time and user, next release number. Each
   * party's balance is booked into the ledger as a receivable or credit note, due {@link
   * #PAYMENT_TERM_DAYS} days after the release (F-25), with the release number as idempotency key.
   * On a re-release, leases that were part of an earlier release but no longer are get their
   * booking reversed. An audit entry records the release (F-81).
   *
   * @param periodId the period
   * @param expectedVersion the version the user started from (F-85)
   * @return the new release number
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is not CALCULATED, or its control totals (R-13) are not met (UC-10 4b)
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     period in the meantime
   */
  int release(long periodId, long expectedVersion);

  /**
   * Reopens a released or closed period (F-46, UC-10 5a): status OPEN, results discarded, the
   * period's days are no longer locked. The ledger bookings stay until the next release corrects
   * them. Administrators only; an audit entry records the reason (F-81).
   *
   * @param periodId the period
   * @param reason why the period is reopened, required, at most 500 characters
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is not RELEASED or CLOSED, or the reason is missing or too long
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     period in the meantime
   */
  void reopen(long periodId, String reason, long expectedVersion);
}
