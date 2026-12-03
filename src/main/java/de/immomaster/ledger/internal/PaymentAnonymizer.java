package de.immomaster.ledger.internal;

import de.immomaster.lease.LeaseAnonymizationService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes payer IBAN and remittance text (Verwendungszweck) of the payments of anonymized leases,
 * also in the change history (F-82, E-11; decision
 * 2026-12-03-ledger-payments-anonymized-with-person). Amount, date, designation, lease and
 * allocations stay, so balances and settlements don't change.
 */
@Service
class PaymentAnonymizer {

  private final PaymentRepository payments;
  private final LeaseAnonymizationService leases;
  private final LeaseLock lock;

  PaymentAnonymizer(PaymentRepository payments, LeaseAnonymizationService leases, LeaseLock lock) {
    this.payments = payments;
    this.leases = leases;
    this.lock = lock;
  }

  /**
   * Anonymizes the payments of one lease. Does nothing if the lease itself is not anonymized,
   * because this can't be undone. Running it again only affects payments added since.
   *
   * @return the number of payments that still had an IBAN or a remittance text
   */
  @Transactional
  public int anonymize(long leaseId) {
    if (!leases.isAnonymized(leaseId)) {
      return 0;
    }
    lock.lock(leaseId);
    List<Payment> withPersonalData =
        payments.findByLease(leaseId).stream().filter(Payment::hasPersonalData).toList();
    withPersonalData.forEach(Payment::anonymize);
    payments.flush();
    // The revision of this change is written at commit and has no personal data any more.
    payments.anonymizeHistory(leaseId);
    return withPersonalData.size();
  }

  /** Anonymized leases with payments that still have personal data, for the daily run. */
  @Transactional(readOnly = true)
  public List<Long> pendingLeases() {
    return payments.leasesWithPersonalData().stream().filter(leases::isAnonymized).toList();
  }
}
