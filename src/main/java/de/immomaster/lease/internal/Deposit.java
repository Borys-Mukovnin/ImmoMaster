package de.immomaster.lease.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.DepositType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.hibernate.envers.Audited;

/** Deposit (Kaution, F-14): type, agreed amount, payments (also instalments) and refund. */
@Entity
@Table(name = "deposit")
@Audited
public class Deposit extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "lease_id", nullable = false, updatable = false)
  private Lease lease;

  @Enumerated(EnumType.STRING)
  @Column(name = "deposit_type", nullable = false, length = 20)
  private DepositType depositType;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  @Column(name = "refund_date")
  private LocalDate refundDate;

  @Column(name = "refund_amount", precision = 14, scale = 2)
  private Money refundAmount;

  @Column(name = "offset_note", length = 1000)
  private String offsetNote;

  /** Why the deposit exceeds the limit of BR-05 / E-22, or null if it doesn't. */
  @Column(name = "excess_reason", length = 500)
  private String excessReason;

  @OneToMany(mappedBy = "deposit", cascade = CascadeType.ALL, orphanRemoval = true)
  @OrderBy("receivedOn, id")
  private List<DepositPayment> payments = new ArrayList<>();

  protected Deposit() {}

  public Deposit(DepositType depositType, Money amount) {
    this.depositType = depositType;
    this.amount = requireCents(amount);
  }

  /** Records the refund at the end of the lease (F-14), with an optional note on offset claims. */
  public void recordRefund(LocalDate refundDate, Money refundAmount, String offsetNote) {
    this.refundDate = refundDate;
    this.refundAmount = requireCents(refundAmount);
    this.offsetNote = offsetNote;
  }

  /** Changes type, agreed amount and the reason for an amount above the limit (F-14, BR-05). */
  public void change(DepositType depositType, Money amount, String excessReason) {
    this.depositType = depositType;
    this.amount = requireCents(amount);
    this.excessReason = excessReason;
  }

  /** Replaces all payments, e.g. after the user edited the list of instalments. */
  public void replacePayments(List<DepositPayment> newPayments) {
    payments.clear();
    newPayments.forEach(this::addPayment);
  }

  /** Removes the offset note and the excess reason, which may name the tenant (F-82). */
  void clearOffsetNote() {
    this.offsetNote = null;
    this.excessReason = null;
  }

  void assignTo(Lease lease) {
    this.lease = lease;
  }

  public DepositPayment addPayment(DepositPayment payment) {
    payment.assignTo(this);
    payments.add(payment);
    return payment;
  }

  public Lease getLease() {
    return lease;
  }

  public DepositType getDepositType() {
    return depositType;
  }

  public Money getAmount() {
    return amount;
  }

  public LocalDate getRefundDate() {
    return refundDate;
  }

  public Money getRefundAmount() {
    return refundAmount;
  }

  public String getOffsetNote() {
    return offsetNote;
  }

  public String getExcessReason() {
    return excessReason;
  }

  public List<DepositPayment> getPayments() {
    return Collections.unmodifiableList(payments);
  }
}
