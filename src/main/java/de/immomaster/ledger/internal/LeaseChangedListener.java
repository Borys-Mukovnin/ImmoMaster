package de.immomaster.ledger.internal;

import de.immomaster.lease.LeaseChangedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * A new or changed lease gets its missing monthly charges right away (F-20), without waiting for
 * the scheduler. Runs after the lease transaction committed, in its own transaction. Changes to
 * months that already have charges are corrections (#12).
 */
@Component
class LeaseChangedListener {

  private final MonthlyChargeService service;

  LeaseChangedListener(MonthlyChargeService service) {
    this.service = service;
  }

  @ApplicationModuleListener
  void on(LeaseChangedEvent event) {
    service.generateFor(event.leaseId(), service.currentMonth());
  }
}
