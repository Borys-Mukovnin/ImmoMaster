package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Read-only view of a lease (Mietvertrag, F-10) for other modules.
 *
 * @param id the lease ID
 * @param leaseNumber the generated lease number, e.g. {@code V-2025-014}
 * @param leaseType residential or garage/parking
 * @param propertyId the property of the lease's units (a lease belongs to one property); {@code
 *     null} if it has no lease unit yet (draft)
 * @param startDate first day of the lease
 * @param endDate last day (fixed term or after termination, F-13); {@code null} = open-ended
 * @param draft {@code true} while the lease is a draft; drafts create no charges
 */
public record LeaseSummary(
    long id,
    String leaseNumber,
    LeaseType leaseType,
    Long propertyId,
    LocalDate startDate,
    LocalDate endDate,
    boolean draft) {

  public LeaseSummary {
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    Objects.requireNonNull(leaseType, "leaseType");
    Objects.requireNonNull(startDate, "startDate");
  }

  /**
   * Returns the lease term.
   *
   * @return start to end, open-ended without an end date
   */
  public DateRange term() {
    return new DateRange(startDate, endDate);
  }
}
