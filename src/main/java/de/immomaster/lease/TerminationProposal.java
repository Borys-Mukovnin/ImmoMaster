package de.immomaster.lease;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The end date proposed for a termination by § 573c Abs. 1 BGB (F-13).
 *
 * @param endDate the proposed last day of the lease, always the last day of a month
 * @param thirdWorkingDay the 3rd working day of the month of receipt; received on or before it,
 *     that month counts towards the notice period
 * @param extensionMonths the months added to a landlord's notice after 5 (3) or 8 years (6) of
 *     tenancy; 0 otherwise
 */
public record TerminationProposal(
    LocalDate endDate, LocalDate thirdWorkingDay, int extensionMonths) {

  public TerminationProposal {
    Objects.requireNonNull(endDate, "endDate");
    Objects.requireNonNull(thirdWorkingDay, "thirdWorkingDay");
  }
}
