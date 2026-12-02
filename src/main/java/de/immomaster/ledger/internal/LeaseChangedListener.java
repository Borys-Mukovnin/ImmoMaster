package de.immomaster.ledger.internal;

import de.immomaster.lease.LeaseChangedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Keeps the charges of a lease in line with the lease (F-20, F-11): corrections for months that
 * already have charges, missing months right away, then the allocation. Runs after the lease
 * transaction committed, in its own transaction.
 */
@Component
class LeaseChangedListener {

  private final CorrectionService corrections;

  LeaseChangedListener(CorrectionService corrections) {
    this.corrections = corrections;
  }

  @ApplicationModuleListener
  void on(LeaseChangedEvent event) {
    corrections.apply(event.leaseId(), event.affectedFrom());
  }
}
