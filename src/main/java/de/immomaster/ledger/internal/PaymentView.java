package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import java.time.LocalDate;

/**
 * A payment for display (F-21). The IBAN is formatted for ADMIN and CLERK and masked for MANAGEMENT
 * (spec 3.3.1).
 *
 * @param leaseId the lease, {@code null} while open
 * @param version for optimistic locking when assigning (F-85)
 */
public record PaymentView(
    long id,
    LocalDate paymentDate,
    Money amount,
    String payerIban,
    String remittanceInfo,
    Long leaseId,
    String source,
    long version) {}
