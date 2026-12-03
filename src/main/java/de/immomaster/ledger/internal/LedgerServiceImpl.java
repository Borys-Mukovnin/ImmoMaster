package de.immomaster.ledger.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.Arrears;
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
  private final LeaseAccounts accounts;
  private final LeaseService leases;
  private final SettlementBookingService settlement;

  LedgerServiceImpl(
      ChargeRepository charges,
      PaymentRepository payments,
      AllocationService allocation,
      LeaseAccounts accounts,
      LeaseService leases,
      SettlementBookingService settlement) {
    this.charges = charges;
    this.payments = payments;
    this.allocation = allocation;
    this.accounts = accounts;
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
      LeaseAccounts.Account account = accounts.account(lease.id(), referenceDate);
      if (!account.isEmpty()) {
        result.add(account.balance());
      }
    }
    return result;
  }

  @Override
  public Arrears arrearsFor(long leaseId, LocalDate referenceDate) {
    return accounts.account(leaseId, referenceDate).arrears();
  }

  @Override
  public List<Arrears> arrearsOfProperty(long propertyId, LocalDate referenceDate) {
    List<Arrears> result = new ArrayList<>();
    for (LeaseSummary lease : leasesUpTo(propertyId, referenceDate)) {
      Arrears arrears = accounts.account(lease.id(), referenceDate).arrears();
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
}
