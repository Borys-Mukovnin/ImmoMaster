package de.immomaster.ledger;

import java.time.YearMonth;
import java.util.Objects;

/**
 * Published after charges or allocations of a lease changed for a month, e.g. new monthly charges,
 * corrections, payment allocation or a settlement booking. Consumers recompute what depends on the
 * account (e.g. settlement resets a CALCULATED period, 2.3.3; reporting alerts).
 */
public record LedgerChangedEvent(long leaseId, YearMonth month) {

  public LedgerChangedEvent {
    Objects.requireNonNull(month, "month");
  }
}
