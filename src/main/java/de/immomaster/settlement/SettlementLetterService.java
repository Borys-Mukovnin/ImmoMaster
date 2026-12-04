package de.immomaster.settlement;

import java.util.List;

/**
 * Settlement letters (Abrechnungsschreiben, F-45) of a released period: created once per release
 * and party, kept in the PDF volume and versioned with the release number (F-46).
 *
 * <p>Once the deletion run anonymized the lease or one of the tenants named in a letter (F-82), the
 * letter is the only place left with the name and address. Such letters are a locked archive that
 * only administrators can open (spec 3.7, 3.3.1), even if another tenant of the lease is not
 * anonymized yet.
 */
public interface SettlementLetterService {

  /**
   * Returns the parties of a released or closed period with the state of their letter (UC-10 step
   * 6).
   *
   * @param periodId the period
   * @return one entry per party, ordered by lease; empty if the period is not released
   */
  List<SettlementLetterStatus> letters(long periodId);

  /**
   * Creates the missing letters of all parties of a period (batch run, F-45). Parties that already
   * have the letter of the current release keep it: a letter is never overwritten.
   *
   * @param periodId the period
   * @return the number of letters created
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is not released (or already closed), or a letter cannot be written (e.g. no bank
   *     account for an amount due)
   */
  int createLetters(long periodId);

  /**
   * Creates the letter of one party if the current release has none yet (single run, F-45).
   *
   * @param periodId the period
   * @param leaseId the party's lease
   * @return true if a letter was created, false if it already existed
   * @throws de.immomaster.common.error.BusinessException with a German message if the period is not
   *     released (or already closed), the lease is not settled in it, or the letter cannot be
   *     written
   */
  boolean createLetter(long periodId, long leaseId);

  /**
   * Loads the stored letter of one party and logs the download in the audit log (F-81).
   *
   * @param periodId the period
   * @param leaseId the party's lease
   * @param actor login of the downloading user
   * @return the letter
   * @throws de.immomaster.common.error.BusinessException with a German message if no letter exists
   *     for the current release
   * @throws org.springframework.security.access.AccessDeniedException if the letter is archived and
   *     the user is not an administrator
   */
  SettlementLetter download(long periodId, long leaseId, String actor);

  /**
   * Loads all stored letters of the current release of a period and logs the download (F-81).
   * Archived letters are included for administrators only.
   *
   * @param periodId the period
   * @param actor login of the downloading user
   * @return the letters, ordered by lease
   * @throws de.immomaster.common.error.BusinessException with a German message if the period has no
   *     letters of its current release
   * @throws org.springframework.security.access.AccessDeniedException if all of them are archived
   *     and the user is not an administrator
   */
  List<SettlementLetter> downloadAll(long periodId, String actor);

  /**
   * Closes a released period once its letters are sent (F-40, spec 2.3.3: ABGESCHLOSSEN means the
   * letters were created and sent). Every party needs the letter of the current release. A closed
   * period keeps its letters for download but gets no new ones; an administrator can still reopen
   * it (F-46). An audit entry records the transition (F-81).
   *
   * @param periodId the period
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the period does
   *     not exist, is not RELEASED, or a party has no letter of the current release
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     period in the meantime
   */
  void markSent(long periodId, long expectedVersion);
}
