package de.immomaster.lease;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.List;

/**
 * The stored deposit of a lease (F-14).
 *
 * @param depositType cash, deposit account or guarantee
 * @param amount the agreed amount
 * @param payments payments received, by date
 * @param received the sum of the payments
 * @param refundDate the day of the refund, or {@code null}
 * @param refundAmount the refunded amount, or {@code null}
 * @param offsetNote what was offset against the refund, or {@code null}
 * @param excessReason why the amount exceeds the limit of BR-05, or {@code null}
 */
public record DepositDetails(
    DepositType depositType,
    Money amount,
    List<DepositPaymentData> payments,
    Money received,
    LocalDate refundDate,
    Money refundAmount,
    String offsetNote,
    String excessReason) {

  public DepositDetails {
    payments = List.copyOf(payments);
  }
}
