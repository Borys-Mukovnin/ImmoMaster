package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.Arrears;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.ledger.MonthlyIncome;
import de.immomaster.ledger.PrepaymentSummary;
import de.immomaster.ledger.SettlementBooking;
import de.immomaster.ledger.internal.Allocator.Result;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ledger read API for reporting (F-23, R-14, F-61, F-62). Figures at a reference date follow
 * decision 2026-12-01-ledger-negative-charges-and-reference-date rule 4: only charges due and
 * payments dated on or before the reference date count, and the allocation is recomputed for that
 * date, so a later payment never reduces past arrears.
 *
 * <p>The settlement methods are in {@link SettlementBookingService} (F-25, F-43).
 */
@Service
@Transactional(readOnly = true)
class LedgerServiceImpl implements LedgerService {

  /** Earlier than any lease: "every lease up to the reference date". */
  private static final LocalDate BEGINNING = LocalDate.of(1900, 1, 1);

  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final AllocationService allocation;
  private final LeaseService leases;
  private final SettlementBookingService settlement;

  LedgerServiceImpl(
      ChargeRepository charges,
      PaymentRepository payments,
      AllocationService allocation,
      LeaseService leases,
      SettlementBookingService settlement) {
    this.charges = charges;
    this.payments = payments;
    this.allocation = allocation;
    this.leases = leases;
    this.settlement = settlement;
  }

  @Override
  public List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period) {
    return settlement.prepaymentsFor(leaseId, period);
  }

  @Override
  @Transactional
  public void bookSettlementResult(SettlementBooking booking) {
    settlement.book(booking);
  }

  @Override
  @Transactional
  public void reverseSettlementResult(long leaseId, long settlementPeriodId, int releaseNumber) {
    settlement.reverse(leaseId, settlementPeriodId, releaseNumber);
  }

  @Override
  public List<LeaseBalance> balancesFor(long propertyId, LocalDate referenceDate) {
    List<LeaseBalance> result = new ArrayList<>();
    for (LeaseSummary lease : leasesUpTo(propertyId, referenceDate)) {
      Account account = account(lease.id(), referenceDate);
      if (!account.isEmpty()) {
        result.add(account.balance());
      }
    }
    return result;
  }

  @Override
  public Arrears arrearsFor(long leaseId, LocalDate referenceDate) {
    return account(leaseId, referenceDate).arrears();
  }

  @Override
  public List<Arrears> arrearsOfProperty(long propertyId, LocalDate referenceDate) {
    List<Arrears> result = new ArrayList<>();
    for (LeaseSummary lease : leasesUpTo(propertyId, referenceDate)) {
      Arrears arrears = account(lease.id(), referenceDate).arrears();
      if (!arrears.isEmpty()) {
        result.add(arrears);
      }
    }
    return result;
  }

  @Override
  public List<MonthlyIncome> incomeByMonth(long propertyId, Year year) {
    Map<YearMonth, Money> received = new HashMap<>();
    Map<YearMonth, Money> due = new HashMap<>();
    Map<YearMonth, Money> paid = new HashMap<>();
    for (LeaseSummary lease : leasesUpTo(propertyId, year.atMonth(12).atEndOfMonth())) {
      List<Payment> leasePayments = payments.findByLease(lease.id());
      for (Payment payment : leasePayments) {
        if (payment.getPaymentDate().getYear() == year.getValue()) {
          received.merge(
              YearMonth.from(payment.getPaymentDate()), payment.getAmount(), Money::plus);
        }
      }
      // Rent charges without settlement lines (results and closings); paid = settled by payments
      // and credits, as the allocation computes it (net - open).
      List<Charge> rentCharges =
          charges.findByLease(lease.id()).stream()
              .filter(c -> c.getChargeType().isRent() && c.getOrigin() != ChargeOrigin.SETTLEMENT)
              .toList();
      Result result =
          Allocator.allocate(
              AllocationService.rows(rentCharges),
              AllocationService.paymentRows(leasePayments),
              allocation.order());
      for (Charge charge : rentCharges) {
        if (charge.getMonth().getYear() != year.getValue()) {
          continue;
        }
        Money net = result.net().getOrDefault(charge.getId(), Money.ZERO);
        Money open = result.open().getOrDefault(charge.getId(), Money.ZERO);
        due.merge(charge.getMonth(), net, Money::plus);
        paid.merge(charge.getMonth(), net.minus(open), Money::plus);
      }
    }
    List<MonthlyIncome> result = new ArrayList<>();
    for (int m = 1; m <= 12; m++) {
      YearMonth month = year.atMonth(m);
      result.add(
          new MonthlyIncome(
              month,
              received.getOrDefault(month, Money.ZERO),
              due.getOrDefault(month, Money.ZERO),
              paid.getOrDefault(month, Money.ZERO)));
    }
    return result;
  }

  @Override
  public List<Money> unassignedPaymentsByMonth(Year year) {
    Map<Integer, Money> perMonth = new HashMap<>();
    for (Payment payment :
        payments.findOpenBetween(year.atDay(1), year.atMonth(12).atEndOfMonth())) {
      perMonth.merge(payment.getPaymentDate().getMonthValue(), payment.getAmount(), Money::plus);
    }
    List<Money> result = new ArrayList<>();
    for (int m = 1; m <= 12; m++) {
      result.add(perMonth.getOrDefault(m, Money.ZERO));
    }
    return result;
  }

  /** Non-draft leases of the property that started on or before the date, ended ones included. */
  private List<LeaseSummary> leasesUpTo(long propertyId, LocalDate date) {
    return leases.leasesOfProperty(propertyId, DateRange.of(BEGINNING, date));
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
