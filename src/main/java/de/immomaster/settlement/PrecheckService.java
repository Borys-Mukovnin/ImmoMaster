package de.immomaster.settlement;

import java.util.Collection;

/**
 * Pre-check of a settlement period (Vorprüfung, F-41, UC-10 step 4): before the engine runs, the
 * data of the period must be complete. Errors block the calculation, warnings must be confirmed by
 * the user. The check always runs on the current data; nothing but the confirmations is stored.
 */
public interface PrecheckService {

  /**
   * Runs the pre-check for a period.
   *
   * @param periodId the settlement period
   * @return the checklist with the confirmations stored for the period
   * @throws de.immomaster.common.error.BusinessException if the period does not exist
   */
  PrecheckResult precheck(long periodId);

  /**
   * Runs the pre-check for a property and settlement year, e.g. for the reporting alert
   * "unvollständige Abrechnungsdaten" (F-64). Works before the period is created: then the calendar
   * year is checked (R-01) and no warning is confirmed.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the checklist
   * @throws de.immomaster.common.error.BusinessException if the property does not exist
   */
  PrecheckResult precheck(long propertyId, int year);

  /**
   * Stores the user's confirmation of warnings for a period (F-41). Replaces earlier confirmations,
   * so the given keys must cover every warning the user wants to keep confirmed.
   *
   * @param periodId the settlement period
   * @param warningKeys the {@link PrecheckItem#key() keys} of the confirmed warnings; each must be
   *     a current warning of the period
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is released or closed, or a key is not a current warning (the data changed since
   *     the checklist was shown)
   */
  void confirmWarnings(long periodId, Collection<String> warningKeys);

  /**
   * Runs the pre-check and refuses a calculation that it does not allow. To be called by the
   * calculation run (F-42) before the engine.
   *
   * @param periodId the settlement period
   * @return the result, which allows the calculation
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, has pre-check errors or unconfirmed warnings
   */
  PrecheckResult requireCalculable(long periodId);
}
