package de.immomaster.lease;

import java.time.LocalDate;
import java.util.List;

/**
 * The lease part of the deletion run for former tenants (F-82, E-11, T-24). The admin module
 * decides who is due (24 months after the later of lease end and release of the last settlement)
 * and asks the administrator to confirm; this service lists ended leases and removes the personal
 * data that lease holds. Persons are anonymized in masterdata.
 */
public interface LeaseAnonymizationService {

  /**
   * Leases that ended on or before a date and are not anonymized yet. Drafts are not included.
   *
   * <p>The 24 months of E-11 run per person from the later of all their lease ends and settlement
   * releases. So pass the day of the run, not a date 24 months back: a filter on the end date alone
   * would miss a person's more recent second lease and make the person look due.
   *
   * @param endedOnOrBefore the latest end date
   * @return ordered by end date, then lease ID
   */
  List<EndedLeaseParties> endedLeases(LocalDate endedOnOrBefore);

  /**
   * Checks whether a person is still, or again, a party of a lease on or after a date. Such a
   * person is a current tenant and not due for anonymization. A party counts only within the lease
   * term, so a co-tenant who left a running lease is a former tenant. Drafts count: they are leases
   * being prepared, and anonymization cannot be undone.
   *
   * @param personId the person
   * @param referenceDate usually the day of the deletion run
   * @return true if the person is a party on the date or later
   */
  boolean hasActiveLease(long personId, LocalDate referenceDate);

  /**
   * Removes the personal data held by a lease and records the day (F-82). Today this is the offset
   * note of its deposits, also in their change history (history is kept only as long as the data it
   * belongs to). Amounts, periods, units and the links to the parties stay, so settlements and
   * account statements remain correct. Administrators only (spec 3.3.1, deletion run).
   *
   * <p>Publishes a {@link LeaseAnonymizedEvent} if the lease was anonymized now. Modules above
   * lease remove their personal data of the lease after the commit.
   *
   * <p>Joins the caller's transaction: an exception marks it for rollback even if the caller
   * catches it. Skip leases that are no longer due by checking {@link #endedLeases} and {@link
   * #hasActiveLease} beforehand, not by catching.
   *
   * @param leaseId the lease
   * @param anonymizedOn the day of the deletion run
   * @return true if the lease was anonymized now, false if it already was (the first day is kept)
   * @throws java.util.NoSuchElementException if the lease does not exist
   * @throws IllegalStateException if the lease is a draft or has not ended on or before {@code
   *     anonymizedOn}
   */
  boolean anonymizeLease(long leaseId, LocalDate anonymizedOn);

  /**
   * Checks whether a lease was anonymized. Personal data that is linked to such a lease later, e.g.
   * by assigning an open payment, is not reached by the deletion run any more and must not be kept.
   *
   * @param leaseId the lease
   * @return true if it was anonymized, false if not or if there is no such lease
   */
  boolean isAnonymized(long leaseId);
}
