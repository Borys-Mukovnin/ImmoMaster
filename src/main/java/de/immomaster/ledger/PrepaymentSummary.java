package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.util.Objects;

/**
 * Prepayments of one type for a lease and period, as settlement needs them (F-43, R-10, E-02).
 *
 * @param type a prepayment type ({@link ChargeType#isPrepayment()})
 * @param due VZ_SOLL: sum of the prepayment charges due in the period (informative, E-02)
 * @param paid VZ_IST: payments allocated to those charges; this is what settlement credits (E-02)
 */
public record PrepaymentSummary(ChargeType type, Money due, Money paid) {

  public PrepaymentSummary {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(due, "due");
    Objects.requireNonNull(paid, "paid");
    if (!type.isPrepayment()) {
      throw new IllegalArgumentException(type + " is not a prepayment type");
    }
  }

  /**
   * Paid minus due, shown informatively in the settlement (E-02). Negative means prepayments are
   * still open; they stay in the ledger as arrears and are not part of the settlement balance.
   */
  public Money difference() {
    return paid.minus(due);
  }
}
