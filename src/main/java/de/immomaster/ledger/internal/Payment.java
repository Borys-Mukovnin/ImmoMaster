package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.common.iban.Iban;
import de.immomaster.common.iban.IbanEncryptionConverter;
import de.immomaster.ledger.ChargeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.Objects;
import org.hibernate.envers.Audited;

/**
 * Incoming payment (Zahlung, F-21). Without a lease it is "open" and waits for clarification (UC-07
 * 2a). The lease is referenced by ID only; the payer IBAN is stored encrypted (spec 3.6).
 */
@Entity
@Table(name = "payment")
@Audited
public class Payment extends LedgerEntity {

  /** Manually entered payments; bank statement import (CAMT, F-24) is R2. */
  static final String SOURCE_MANUAL = "MANUAL";

  @Column(name = "lease_id")
  private Long leaseId;

  @Column(name = "payment_date", nullable = false)
  private LocalDate paymentDate;

  @Column(nullable = false, precision = 14, scale = 2)
  private Money amount;

  @Convert(converter = IbanEncryptionConverter.class)
  @Column(name = "payer_iban", columnDefinition = "TEXT")
  private String payerIban;

  @Column(name = "remittance_info", length = 500)
  private String remittanceInfo;

  @Column(nullable = false, length = 20)
  private String source = SOURCE_MANUAL;

  /** Payment designation of the tenant (§ 366 Abs. 1 BGB, F-22); null = allocation per E-03. */
  @Enumerated(EnumType.STRING)
  @Column(length = 30)
  private ChargeType designation;

  protected Payment() {}

  /**
   * Creates a manually entered payment.
   *
   * @param amount greater than 0, in cents
   * @param payerIban the payer's IBAN, valid (BR-06) or null; stored normalized
   * @param leaseId the lease, or null to leave the payment open
   * @param designation the payment designation (§ 366 Abs. 1 BGB), or null
   */
  Payment(
      LocalDate paymentDate,
      Money amount,
      String payerIban,
      String remittanceInfo,
      Long leaseId,
      ChargeType designation) {
    this.designation = designation;
    this.paymentDate = Objects.requireNonNull(paymentDate, "paymentDate");
    this.amount = requireCents(Objects.requireNonNull(amount, "amount"));
    if (!amount.isPositive()) {
      throw new IllegalArgumentException("payment amount must be > 0: " + amount);
    }
    if (payerIban != null && !payerIban.isBlank()) {
      if (!Iban.isValid(payerIban)) {
        throw new IllegalArgumentException("invalid IBAN");
      }
      this.payerIban = Iban.normalize(payerIban);
    }
    this.remittanceInfo =
        remittanceInfo == null || remittanceInfo.isBlank() ? null : remittanceInfo.strip();
    this.leaseId = leaseId;
  }

  /** Sets or removes the payment designation (UC-07 step 4); the allocation is recomputed. */
  void designate(ChargeType designation) {
    this.designation = designation;
  }

  public ChargeType getDesignation() {
    return designation;
  }

  /** Assigns an open payment to a lease (UC-07 2a, clarification). */
  void assignTo(long leaseId) {
    if (this.leaseId != null) {
      throw new IllegalStateException("payment " + getId() + " is already assigned");
    }
    this.leaseId = leaseId;
  }

  /** Whether the payment still has an IBAN or a remittance text. */
  boolean hasPersonalData() {
    return payerIban != null || remittanceInfo != null;
  }

  /**
   * Removes the personal data of the payer (F-82); a new one must be added here and in the history.
   */
  void anonymize() {
    payerIban = null;
    remittanceInfo = null;
  }

  public Long getLeaseId() {
    return leaseId;
  }

  public LocalDate getPaymentDate() {
    return paymentDate;
  }

  public Money getAmount() {
    return amount;
  }

  /** The payer IBAN in clear text, or null; mask it for read-only roles (3.3.1). */
  public String getPayerIban() {
    return payerIban;
  }

  public String getRemittanceInfo() {
    return remittanceInfo;
  }

  public String getSource() {
    return source;
  }

  public boolean isOpen() {
    return leaseId == null;
  }
}
