package de.immomaster.lease;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Published when a termination was recorded or corrected (F-13). Listeners should use
 * {@code @ApplicationModuleListener}, so they run after the commit. The lease ends on {@code
 * endDate}; if that changed the term, a {@link LeaseChangedEvent} is published as well, so the
 * ledger corrects the charges.
 *
 * @param leaseId the lease
 * @param propertyId the property of the lease, {@code null} if it has no lease unit
 * @param terminatedBy who terminated
 * @param receivedOn the day the termination was received
 * @param endDate the last day of the lease
 */
public record LeaseTerminatedEvent(
    long leaseId,
    Long propertyId,
    TerminatingParty terminatedBy,
    LocalDate receivedOn,
    LocalDate endDate) {

  public LeaseTerminatedEvent {
    Objects.requireNonNull(terminatedBy, "terminatedBy");
    Objects.requireNonNull(receivedOn, "receivedOn");
    Objects.requireNonNull(endDate, "endDate");
  }
}
