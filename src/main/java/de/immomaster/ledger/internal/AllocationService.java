package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LedgerChangedEvent;
import de.immomaster.ledger.internal.Allocator.Allocation;
import de.immomaster.ledger.internal.Allocator.ChargeRow;
import de.immomaster.ledger.internal.Allocator.PaymentRow;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Allocates the payments of a lease to its charges (F-22, E-03, UC-07 steps 3–4, 3a). The
 * allocation is always recomputed for the whole lease (see {@link Allocator}), so new charges,
 * corrections, assignments and designation changes all lead to the same, deterministic result.
 */
@Service
@Transactional(readOnly = true)
public class AllocationService {

  /** System parameter with the E-03 allocation order, comma-separated charge types. */
  static final String ORDER_PARAMETER = "ledger.allocation-order";

  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final LeaseLock lock;
  private final ApplicationEventPublisher events;
  private final ObjectProvider<SystemParameters> parameters;

  AllocationService(
      ChargeRepository charges,
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      LeaseLock lock,
      ApplicationEventPublisher events,
      ObjectProvider<SystemParameters> parameters) {
    this.charges = charges;
    this.payments = payments;
    this.allocations = allocations;
    this.lock = lock;
    this.events = events;
    this.parameters = parameters;
  }

  /** Recomputes the allocation after a payment change (see {@link #reallocate(long, boolean)}). */
  @Transactional
  public void reallocate(long leaseId) {
    reallocate(leaseId, false);
  }

  /**
   * Recomputes and stores the allocation of all payments of a lease. Only rows that changed are
   * written (one row per payment and charge), so the audit trail (F-81) shows real changes.
   *
   * <p>Publishes a {@link LedgerChangedEvent} for every month whose payment allocation changed.
   * Credits from negative charges settle charges without a row; so if anything changed, or {@code
   * chargesChanged} (e.g. a correction, #12), every month settled by a credit is reported as well.
   *
   * @param chargesChanged whether the caller changed charges other than adding new months
   */
  @Transactional
  public void reallocate(long leaseId, boolean chargesChanged) {
    lock.lock(leaseId);
    List<Charge> leaseCharges = charges.findByLease(leaseId);
    List<Payment> leasePayments = payments.findByLease(leaseId);
    Result result = Allocator.allocate(rows(leaseCharges), paymentRows(leasePayments), order());
    checkInvariants(leaseCharges, leasePayments, result);

    Map<String, PaymentAllocation> existing = new HashMap<>();
    Set<Long> changedCharges = new HashSet<>();
    for (PaymentAllocation row : allocations.findByLease(leaseId)) {
      PaymentAllocation duplicate = existing.put(key(row.getPaymentId(), row.getChargeId()), row);
      if (duplicate != null) {
        allocations.delete(duplicate);
        changedCharges.add(duplicate.getChargeId());
      }
    }
    Map<String, Allocation> wanted = new HashMap<>();
    result.allocations().forEach(a -> wanted.put(key(a.paymentId(), a.chargeId()), a));
    for (Map.Entry<String, PaymentAllocation> entry : existing.entrySet()) {
      if (!wanted.containsKey(entry.getKey())) {
        allocations.delete(entry.getValue());
        changedCharges.add(entry.getValue().getChargeId());
      }
    }
    for (Map.Entry<String, Allocation> entry : wanted.entrySet()) {
      Allocation a = entry.getValue();
      PaymentAllocation row = existing.get(entry.getKey());
      if (row == null) {
        allocations.save(new PaymentAllocation(a.paymentId(), a.chargeId(), a.amount()));
        changedCharges.add(a.chargeId());
      } else if (!row.getAmount().equals(a.amount())) {
        row.changeAmount(a.amount());
        changedCharges.add(a.chargeId());
      }
    }

    Set<YearMonth> months = new TreeSet<>();
    Map<Long, Money> allocated = new HashMap<>();
    result.allocations().forEach(a -> allocated.merge(a.chargeId(), a.amount(), Money::plus));
    for (Charge charge : leaseCharges) {
      Money net = result.net().getOrDefault(charge.getId(), Money.ZERO);
      Money open = result.open().getOrDefault(charge.getId(), Money.ZERO);
      Money byCredit = net.minus(open).minus(allocated.getOrDefault(charge.getId(), Money.ZERO));
      boolean creditSettled = byCredit.isPositive();
      if (changedCharges.contains(charge.getId())
          || (creditSettled && (chargesChanged || !changedCharges.isEmpty()))) {
        months.add(charge.getMonth());
      }
    }
    months.forEach(month -> events.publishEvent(new LedgerChangedEvent(leaseId, month)));
  }

  /**
   * Σ allocations per payment ≤ payment amount and per charge ≤ its net amount (2.3). The
   * allocation guarantees it by construction; this check makes a bug fail instead of being stored.
   */
  private static void checkInvariants(
      List<Charge> leaseCharges, List<Payment> leasePayments, Result result) {
    Map<Long, Money> perPayment = new HashMap<>();
    Map<Long, Money> perCharge = new HashMap<>();
    for (Allocation a : result.allocations()) {
      perPayment.merge(a.paymentId(), a.amount(), Money::plus);
      perCharge.merge(a.chargeId(), a.amount(), Money::plus);
    }
    for (Payment p : leasePayments) {
      if (perPayment.getOrDefault(p.getId(), Money.ZERO).isGreaterThan(p.getAmount())) {
        throw new IllegalStateException("payment " + p.getId() + " over-allocated");
      }
    }
    for (Charge c : leaseCharges) {
      if (perCharge.getOrDefault(c.getId(), Money.ZERO).isGreaterThan(c.getAmount().abs())) {
        throw new IllegalStateException("charge " + c.getId() + " over-allocated");
      }
    }
  }

  /**
   * Shows how a new payment would be allocated, without saving anything (payment form, UC-07 step
   * 3).
   *
   * @param designation the payment designation, null for none
   * @return the lines the payment would settle, and the credit it would leave
   */
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public AllocationPreview preview(
      long leaseId, LocalDate paymentDate, Money amount, ChargeType designation) {
    // Highest ID: on the same day it comes after existing payments, exactly as once it is saved.
    return preview(Long.MAX_VALUE, leaseId, paymentDate, amount, designation);
  }

  /**
   * Shows how an open payment would be allocated once it is assigned to a lease, without saving
   * anything (UC-07 2a). It keeps its place among the lease's payments of the same day.
   *
   * @param paymentId the open payment
   * @return the lines the payment would settle, and the credit it would leave
   */
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public AllocationPreview previewAssignment(
      long paymentId, long leaseId, LocalDate paymentDate, Money amount, ChargeType designation) {
    return preview(paymentId, leaseId, paymentDate, amount, designation);
  }

  private AllocationPreview preview(
      long previewId, long leaseId, LocalDate paymentDate, Money amount, ChargeType designation) {
    Objects.requireNonNull(paymentDate, "paymentDate");
    if (amount == null || !amount.isPositive()) {
      throw new IllegalArgumentException("amount must be > 0");
    }
    List<Charge> leaseCharges = charges.findByLease(leaseId);
    List<PaymentRow> rows = new ArrayList<>(paymentRows(leaseId));
    rows.add(new PaymentRow(previewId, paymentDate, amount, designation));
    Result result = Allocator.allocate(rows(leaseCharges), rows, order());

    Map<Long, Charge> byId = new HashMap<>();
    leaseCharges.forEach(c -> byId.put(c.getId(), c));
    List<AllocationPreview.Line> lines =
        result.allocations().stream()
            .filter(a -> a.paymentId() == previewId)
            .map(a -> {
              Charge c = byId.get(a.chargeId());
              return new AllocationPreview.Line(
                  c.getMonth(), c.getChargeType(), c.getDueDate(), a.amount());
            })
            .sorted(
                java.util.Comparator.comparing(AllocationPreview.Line::dueDate)
                    .thenComparing(AllocationPreview.Line::month))
            .toList();
    return new AllocationPreview(lines, result.unallocated().get(previewId));
  }

  /** The E-03 allocation order: system parameter if set and valid, else the default. */
  List<ChargeType> order() {
    SystemParameters params = parameters.getIfAvailable();
    if (params == null) {
      return Allocator.DEFAULT_ORDER;
    }
    return params
        .find(ORDER_PARAMETER)
        .map(value -> Allocator.order(List.of(value.split(","))))
        .orElse(Allocator.DEFAULT_ORDER);
  }

  private List<PaymentRow> paymentRows(long leaseId) {
    return paymentRows(payments.findByLease(leaseId));
  }

  static List<PaymentRow> paymentRows(List<Payment> leasePayments) {
    return leasePayments.stream()
        .map(p -> new PaymentRow(p.getId(), p.getPaymentDate(), p.getAmount(), p.getDesignation()))
        .toList();
  }

  static List<ChargeRow> rows(List<Charge> leaseCharges) {
    return leaseCharges.stream()
        .map(c ->
            new ChargeRow(
                c.getId(), c.getMonth(), c.getChargeType(), c.getDueDate(), c.getAmount()))
        .toList();
  }

  private static String key(long paymentId, long chargeId) {
    return paymentId + "/" + chargeId;
  }
}
