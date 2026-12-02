package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.util.Objects;

/**
 * Prepayments of one type for a lease and period, as settlement needs them (F-43, R-10, E-02). Both
 * amounts are sums over the months of the period, each month counted with at least 0 (see {@link
 * LedgerService#prepaymentsFor}), so {@code 0 <= paid <= due} always holds.
 *
 * @param type a prepayment type ({@link ChargeType#isPrepayment()})
 * @param due VZ_SOLL: sum over the months of the net prepayment charges; a month whose net amount
 *     is negative counts as 0 (the negative rest is a credit in the ledger). Informative (E-02)
 * @param paid VZ_IST: what payments and credits settled on those charges, capped at the month's
 *     VZ_SOLL; this is what settlement credits (E-02)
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
   * means prepayments are still open. They are not part of the settlement balance, and the ledger
   * closes them when the settlement is released (decision
   * 2026-12-01-ledger-negative-charges-and-reference-date, rule 5).
   */
  public Money difference() {
    return paid.minus(due);
  }
}
