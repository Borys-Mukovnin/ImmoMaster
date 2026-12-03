package de.immomaster.lease;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.List;

/**
 * The deposit of a lease as entered in the form (F-14).
 *
 * @param depositType cash, deposit account or guarantee
 * @param amount the agreed amount
 * @param payments payments received so far, also instalments; may be empty
 * @param refundDate the day of the refund, or {@code null} while not refunded
 * @param refundAmount the refunded amount, or {@code null} while not refunded
 * @param offsetNote what was offset against the refund, or {@code null}
 * @param excessReason why the amount exceeds the limit of BR-05, or {@code null}
 */
public record DepositData(
    DepositType depositType,
    Money amount,
    List<DepositPaymentData> payments,
    LocalDate refundDate,
    Money refundAmount,
    String offsetNote,
    String excessReason) {

  public DepositData {
    payments = payments == null ? List.of() : List.copyOf(payments);
  }
}
