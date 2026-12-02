package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.util.Objects;

/**
 * Prepayments of one type for a lease and period, as settlement needs them (F-43, R-10, E-02).
 *
 * @param type a prepayment type ({@link ChargeType#isPrepayment()})
 * @param due VZ_SOLL: net sum of the prepayment charges of the period (informative, E-02)
 * @param paid VZ_IST: what was paid on those charges, capped at {@code due}; this is what
 *     settlement credits (E-02)
 */
public record PrepaymentSummary(ChargeType type, Money due, Money paid) {

  public PrepaymentSummary {
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(due, "due");
    Objects.requireNonNull(paid, "paid");
    if (!type.isPrepayment()) {
      throw new IllegalArgumentException(type + " is not a prepayment type");
    }
    if (paid.isNegative() || paid.isGreaterThan(due)) {
      throw new IllegalArgumentException(
          "paid must be between 0 and due (" + due + "), was " + paid);
    }
  }

  /**
   * Paid minus due, shown informatively in the settlement (E-02). Never positive; a negative value
   * means prepayments are still open. They stay in the ledger as arrears and are not part of the
   * settlement balance.
   */
  public Money difference() {
    return paid.minus(due);
  }
}
