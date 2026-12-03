package de.immomaster.ledger.internal;

import de.immomaster.ledger.PaymentAnonymizationService;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link PaymentAnonymizationService} on the payments of a lease. */
@Service
class PaymentAnonymizationServiceImpl implements PaymentAnonymizationService {

  private final PaymentRepository payments;
  private final LeaseLock lock;

  PaymentAnonymizationServiceImpl(PaymentRepository payments, LeaseLock lock) {
    this.payments = payments;
    this.lock = lock;
  }

  @Override
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public int anonymizePayments(long leaseId) {
    lock.lock(leaseId);
    List<Payment> withPersonalData =
        payments.findByLease(leaseId).stream().filter(Payment::hasPersonalData).toList();
    withPersonalData.forEach(Payment::anonymize);
    payments.flush();
    // The revision of this change is written at commit and has no personal data any more.
    payments.anonymizeHistory(leaseId);
    return withPersonalData.size();
  }
}
