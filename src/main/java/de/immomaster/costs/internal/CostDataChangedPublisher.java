package de.immomaster.costs.internal;

import de.immomaster.costs.CostDataChangedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Publishes {@link CostDataChangedEvent} for the costs write services. Call it inside the service
 * transaction; settlement receives the event after commit (spec 2.3.3).
 */
@Component
public class CostDataChangedPublisher {

  private final ApplicationEventPublisher events;

  CostDataChangedPublisher(ApplicationEventPublisher events) {
    this.events = events;
  }

  /**
   * Reports that cost data of a property and settlement year changed.
   *
   * @param propertyId the property
   * @param year the settlement year
   */
  public void changed(long propertyId, int year) {
    events.publishEvent(new CostDataChangedEvent(propertyId, year));
  }
}
