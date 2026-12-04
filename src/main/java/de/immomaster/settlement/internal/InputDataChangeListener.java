package de.immomaster.settlement.internal;

import de.immomaster.costs.CostDataChangedEvent;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.RentalUnitChangedEvent;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Resets CALCULATED settlement periods when their input data changes (spec 2.3.3). As application
 * module listeners these run after the publishing transaction commits, each in its own transaction;
 * an event may be delivered again after a failure, which {@link PeriodResetService} tolerates.
 */
@Component
class InputDataChangeListener {

  private final PeriodResetService reset;

  InputDataChangeListener(PeriodResetService reset) {
    this.reset = reset;
  }

  @ApplicationModuleListener
  void on(CostDataChangedEvent event) {
    reset.costDataChanged(event.propertyId(), event.year());
  }

  @ApplicationModuleListener
  void on(LeaseChangedEvent event) {
    reset.leaseChanged(event.leaseId(), event.propertyId(), event.affectedFrom());
  }

  @ApplicationModuleListener
  void on(LedgerChangedEvent event) {
    reset.ledgerChanged(event.leaseId(), event.month());
  }

  @ApplicationModuleListener
  void on(PropertyChangedEvent event) {
    reset.masterDataChanged(event.propertyId());
  }

  @ApplicationModuleListener
  void on(RentalUnitChangedEvent event) {
    reset.masterDataChanged(event.propertyId());
  }
}
