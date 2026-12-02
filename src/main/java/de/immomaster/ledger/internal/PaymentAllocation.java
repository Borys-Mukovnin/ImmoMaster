package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * The part of a payment that settles a charge (Verrechnung, F-22). Recomputed by {@link
 * AllocationService} whenever charges, payments or designations of the lease change.
 */
@Entity
@Table(name = "payment_allocation")
@Audited
public class PaymentAllocation extends LedgerEntity {

  @Column(name = "payment_id", nullable = false)
  private Long paymentId;

  @Column(name = "charge_id", nullable = false)
  private Long chargeId;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  protected PaymentAllocation() {}

  PaymentAllocation(long paymentId, long chargeId, Money amount) {
    this.paymentId = paymentId;
    this.chargeId = chargeId;
    this.amount = requireCents(Objects.requireNonNull(amount, "amount"));
    if (!amount.isPositive()) {
      throw new IllegalArgumentException("allocation must be > 0: " + amount);
    }
  }

  public long getPaymentId() {
    return paymentId;
  }

  public long getChargeId() {
    return chargeId;
  }

  public Money getAmount() {
    return amount;
  }

  /** Changes the allocated amount after a recomputation (> 0, in cents). */
  void changeAmount(Money newAmount) {
    if (!newAmount.isPositive()) {
      throw new IllegalArgumentException("allocation must be > 0: " + newAmount);
    }
    this.amount = requireCents(newAmount);
  }
}
