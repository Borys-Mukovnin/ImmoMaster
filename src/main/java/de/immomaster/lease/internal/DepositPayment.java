package de.immomaster.lease.internal;

import de.immomaster.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.envers.Audited;

/** Payment received on a deposit (F-14), e.g. one of three instalments. */
@Entity
@Table(name = "deposit_payment")
@Audited
public class DepositPayment extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "deposit_id", nullable = false, updatable = false)
  private Deposit deposit;

  @Column(name = "received_on", nullable = false)
  private LocalDate receivedOn;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  protected DepositPayment() {}

  public DepositPayment(LocalDate receivedOn, Money amount) {
    this.receivedOn = receivedOn;
    this.amount = requireCents(amount);
  }

  void assignTo(Deposit deposit) {
    this.deposit = deposit;
  }

  public Deposit getDeposit() {
    return deposit;
  }

  public LocalDate getReceivedOn() {
    return receivedOn;
  }

  public Money getAmount() {
    return amount;
  }
}
