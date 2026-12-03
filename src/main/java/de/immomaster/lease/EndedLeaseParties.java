package de.immomaster.lease;

import java.util.List;
import java.util.Objects;

/**
 * An ended lease with the persons who were its parties, as input for the deletion run (F-82, E-11).
 *
 * @param lease the lease; its end date is set
 * @param partyPersonIds the persons who were a party at any time, ascending, without duplicates
 */
public record EndedLeaseParties(LeaseSummary lease, List<Long> partyPersonIds) {

  public EndedLeaseParties {
    Objects.requireNonNull(lease, "lease");
    partyPersonIds = List.copyOf(partyPersonIds);
  }
}
