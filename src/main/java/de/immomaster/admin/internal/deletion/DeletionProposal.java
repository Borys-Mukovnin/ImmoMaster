package de.immomaster.admin.internal.deletion;

import java.time.LocalDate;
import java.util.List;

/**
 * A former tenant whose personal data is due for anonymization. Stored in the deletion run, so it
 * holds IDs and a date only, no personal data (spec 3.7).
 *
 * @param personId the person
 * @param leaseIds the person's leases to anonymize with them, ascending; without leases that have
 *     another party who is not due yet
 * @param dueSince the day the retention period ended
 */
public record DeletionProposal(long personId, List<Long> leaseIds, LocalDate dueSince) {

  public DeletionProposal {
    leaseIds = List.copyOf(leaseIds);
  }
}
