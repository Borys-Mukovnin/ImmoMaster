package de.immomaster.settlement.engine;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * The share of one party (lease) in one cost line: Anteil = Umlagebetrag × E / G_k (R-06),
 * unrounded (R-12).
 *
 * @param leaseId the lease
 * @param units the party's key units E, summed over its segments
 * @param share the party's share
 */
public record PartyCostShare(long leaseId, BigDecimal units, Money share) {

  /** Checks for nulls. */
  public PartyCostShare {
    Objects.requireNonNull(units, "units");
    Objects.requireNonNull(share, "share");
  }
}
