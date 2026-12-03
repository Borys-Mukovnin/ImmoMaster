package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes the account of a lease at a reference date (F-23, R-14), for the ledger API and the
 * ledger pages. A bean of its own, so the pages don't depend on the implementation of {@link
 * de.immomaster.ledger.LedgerService}, which other modules' tests replace with a mock.
 */
@Component
@Transactional(readOnly = true)
class LeaseAccounts {

  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final AllocationService allocation;

  LeaseAccounts(
      ChargeRepository charges, PaymentRepository payments, AllocationService allocation) {
    this.charges = charges;
    this.payments = payments;
    this.allocation = allocation;
  }

  /** The account of a lease at a reference date (rule 4), with the allocation recomputed for it. */
  Account account(long leaseId, LocalDate referenceDate) {
    List<Charge> dueCharges =
        charges.findByLease(leaseId).stream()
            .filter(c -> !c.getDueDate().isAfter(referenceDate))
            .toList();
    List<Payment> madePayments =
        payments.findByLease(leaseId).stream()
            .filter(p -> !p.getPaymentDate().isAfter(referenceDate))
            .toList();
    Result result =
        Allocator.allocate(
            AllocationService.rows(dueCharges),
            AllocationService.paymentRows(madePayments),
            allocation.order());
    return new Account(leaseId, referenceDate, dueCharges, madePayments, result);
  }

  /** Charges and payments of one lease up to a reference date, with their allocation. */
  record Account(
      long leaseId,
      LocalDate referenceDate,
      List<Charge> charges,
      List<Payment> payments,
      Result result) {

    boolean isEmpty() {
      return charges.isEmpty() && payments.isEmpty();
    }

    LeaseBalance balance() {
      Money due = Money.sum(charges.stream().map(Charge::getAmount).toList());
      Money paid = Money.sum(payments.stream().map(Payment::getAmount).toList());
      return new LeaseBalance(leaseId, referenceDate, due, paid, arrears().total());
    }

    /** Open amounts per month, type and due date (R-14); credits are already applied. */
    Arrears arrears() {
      return new Arrears(
          leaseId,
          referenceDate,
          lines().stream().filter(l -> l.due().minus(l.paid()).isPositive()).toList());
    }

    /**
     * Due and paid per month, type and due date (F-23), paid ones included; credits are already
     * applied, charges netted to 0 or below are left out.
     */
    List<ArrearsItem> lines() {
      Map<String, Money[]> items = new LinkedHashMap<>();
      Map<String, Charge> first = new HashMap<>();
      for (Charge charge : charges) {
        Money net = result.net().getOrDefault(charge.getId(), Money.ZERO);
        if (!net.isPositive()) {
          continue;
        }
        Money open = result.open().getOrDefault(charge.getId(), Money.ZERO);
        String key = charge.getMonth() + "/" + charge.getChargeType() + "/" + charge.getDueDate();
        first.putIfAbsent(key, charge);
        items.merge(
            key,
            new Money[] {net, net.minus(open)},
            (a, b) -> new Money[] {a[0].plus(b[0]), a[1].plus(b[1])});
      }
      List<ArrearsItem> list = new ArrayList<>();
      items.forEach((key, sums) -> {
        Charge c = first.get(key);
        list.add(
            new ArrearsItem(c.getMonth(), c.getChargeType(), c.getDueDate(), sums[0], sums[1]));
      });
      return list;
    }
  }
}
