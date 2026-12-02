package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A party of a lease (Vertragspartei, F-10, F-12) with its validity.
 *
 * @param personId the person (masterdata)
 * @param role main tenant or co-tenant
 * @param validFrom first day as a party
 * @param validTo last day as a party, {@code null} = still a party
 */
public record LeasePartySummary(
    long personId, PartyRole role, LocalDate validFrom, LocalDate validTo) {

  public LeasePartySummary {
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(validFrom, "validFrom");
  }

  /**
   * Returns the validity.
   *
   * @return valid from to valid to, open-ended without an end
   */
  public DateRange validity() {
    return new DateRange(validFrom, validTo);
  }
}
