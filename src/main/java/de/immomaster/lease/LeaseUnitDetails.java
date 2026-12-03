package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A lease unit (Vertragsposition) with what is needed to show and check it on its own, e.g. the
 * rows of the consumption entry form (F-36): lease number, property and the lease's parties.
 *
 * @param leaseUnit the lease unit; its {@code active} days are its validity within the lease term,
 *     not cut to any requested period
 * @param leaseNumber the number of its lease, e.g. {@code V-2025-014}
 * @param propertyId the property of its rental unit
 * @param parties all parties of its lease, past and current, ordered by valid from, then person ID;
 *     names come from masterdata by person ID
 */
public record LeaseUnitDetails(
    LeaseUnitSummary leaseUnit,
    String leaseNumber,
    long propertyId,
    List<LeasePartySummary> parties) {

  public LeaseUnitDetails {
    Objects.requireNonNull(leaseUnit, "leaseUnit");
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    parties = List.copyOf(parties);
  }

  /**
   * Returns the days within a period on which the lease unit is in force, e.g. its part of a
   * settlement year.
   *
   * @param period the period; may be open-ended
   * @return the active days cut to the period, empty if it is not in force then
   */
  public Optional<DateRange> activeIn(DateRange period) {
    return leaseUnit.active().intersection(period);
  }
}
