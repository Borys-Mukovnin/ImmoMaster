package de.immomaster.lease;

import de.immomaster.common.Money;
import java.time.LocalDate;

/**
 * A payment received on a deposit (F-14), e.g. one of three instalments.
 *
 * @param receivedOn the day the money arrived
 * @param amount the amount received, positive
 */
public record DepositPaymentData(LocalDate receivedOn, Money amount) {}
