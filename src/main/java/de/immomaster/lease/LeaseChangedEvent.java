package de.immomaster.lease;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Published after commit when something of a lease changed that affects charges or occupancy: a new
 * or changed condition period, start or end date, termination, lease units (F-10 to F-13). The
 * ledger recomputes the charges from {@code affectedFrom} on (retroactive corrections); other
 * modules may refresh derived data.
 *
 * <p>Published by the lease write services: {@link LeaseWriteService} when a lease becomes active
 * (F-10); later also by condition period changes, party changes and termination (#30 to #32).
 *
 * @param leaseId the lease
 * @param propertyId the property of the lease, {@code null} if it has no lease unit
 * @param affectedFrom first day whose figures may have changed
 */
public record LeaseChangedEvent(long leaseId, Long propertyId, LocalDate affectedFrom) {

  public LeaseChangedEvent {
    Objects.requireNonNull(affectedFrom, "affectedFrom");
  }
}
