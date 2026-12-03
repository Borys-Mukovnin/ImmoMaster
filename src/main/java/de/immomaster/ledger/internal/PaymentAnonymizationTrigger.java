package de.immomaster.ledger.internal;

import de.immomaster.lease.LeaseAnonymizedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Starts {@link PaymentAnonymizer}: right after the deletion run anonymized a lease, and once a day
 * for what that missed. The daily run makes up for a failed event, which nobody repeats, and finds
 * payments that were assigned to an already anonymized lease.
 */
@Component
class PaymentAnonymizationTrigger {

  private static final Logger log = LoggerFactory.getLogger(PaymentAnonymizationTrigger.class);

  private final PaymentAnonymizer anonymizer;

  PaymentAnonymizationTrigger(PaymentAnonymizer anonymizer) {
    this.anonymizer = anonymizer;
  }

  @ApplicationModuleListener
  void on(LeaseAnonymizedEvent event) {
    anonymizer.anonymize(event.leaseId());
  }

  /** Each lease has its own transaction, so one that fails doesn't stop the others. */
  @Scheduled(
      cron = "${immomaster.ledger.payment-anonymization-cron}",
      zone = "${immomaster.ledger.payment-anonymization-zone}")
  void run() {
    for (long leaseId : anonymizer.pendingLeases()) {
      try {
        log.info("Lease {}: {} payments anonymized", leaseId, anonymizer.anonymize(leaseId));
      } catch (RuntimeException e) {
        log.warn("Lease {}: payments not anonymized, retried tomorrow", leaseId, e);
      }
    }
  }
}
