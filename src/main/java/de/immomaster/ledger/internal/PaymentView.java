package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;

/**
 * A payment for display (F-21). The IBAN is formatted for ADMIN and CLERK and masked for MANAGEMENT
 * (spec 3.3.1).
 *
 * @param leaseId the lease, {@code null} while open
 * @param designation the payment designation (F-22), {@code null} = allocation per E-03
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
    ChargeType designation,
    long version) {}
