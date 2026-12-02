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

  /**
   * Recomputes and stores the allocation of all payments of a lease. Publishes a {@link
   * LedgerChangedEvent} for every month whose allocation changed.
   */
  @Transactional
  public void reallocate(long leaseId) {
    lock.lock(leaseId);
    List<Charge> leaseCharges = charges.findByLease(leaseId);
    Result result = Allocator.allocate(rows(leaseCharges), paymentRows(leaseId), order());

    List<PaymentAllocation> existing = allocations.findByLease(leaseId);
    Map<String, Money> before = new HashMap<>();
    existing.forEach(
        a -> before.merge(key(a.getPaymentId(), a.getChargeId()), a.getAmount(), Money::plus));
    Map<String, Money> after = new HashMap<>();
    result.allocations().forEach(a -> after.put(key(a.paymentId(), a.chargeId()), a.amount()));
    if (before.equals(after)) {
      return;
    }

    Set<Long> changedCharges = new HashSet<>();
    Set<String> keys = new HashSet<>(before.keySet());
    keys.addAll(after.keySet());
    for (String key : keys) {
      if (!Objects.equals(before.get(key), after.get(key))) {
        changedCharges.add(Long.parseLong(key.substring(key.indexOf('/') + 1)));
      }
    }
    allocations.deleteAll(existing);
    allocations.flush();
    for (Allocation a : result.allocations()) {
      allocations.save(new PaymentAllocation(a.paymentId(), a.chargeId(), a.amount()));
    }
    Set<YearMonth> months = new TreeSet<>();
    leaseCharges.stream()
        .filter(c -> changedCharges.contains(c.getId()))
        .forEach(c -> months.add(c.getMonth()));
    months.forEach(month -> events.publishEvent(new LedgerChangedEvent(leaseId, month)));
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
    Objects.requireNonNull(paymentDate, "paymentDate");
    if (amount == null || !amount.isPositive()) {
      throw new IllegalArgumentException("amount must be > 0");
    }
    List<Charge> leaseCharges = charges.findByLease(leaseId);
    List<PaymentRow> rows = new ArrayList<>(paymentRows(leaseId));
    long previewId = -1;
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
    return payments.findByLease(leaseId).stream()
        .map(p -> new PaymentRow(p.getId(), p.getPaymentDate(), p.getAmount(), p.getDesignation()))
        .toList();
  }

  private static List<ChargeRow> rows(List<Charge> leaseCharges) {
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
