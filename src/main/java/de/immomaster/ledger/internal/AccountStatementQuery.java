package de.immomaster.ledger.internal;

import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the account statement of a lease for the ledger pages (F-23, figure 8). */
@Service
@Transactional(readOnly = true)
public class AccountStatementQuery {

  private final LedgerServiceImpl ledger;
  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final AllocationService allocation;
  private final LeaseService leases;
  private final PersonService persons;

  AccountStatementQuery(
      LedgerServiceImpl ledger,
      ChargeRepository charges,
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      AllocationService allocation,
      LeaseService leases,
      PersonService persons) {
    this.ledger = ledger;
    this.charges = charges;
    this.payments = payments;
    this.allocations = allocations;
    this.allocation = allocation;
    this.leases = leases;
    this.persons = persons;
  }

  /**
   * The account statement of a lease at a reference date (F-23, R-14).
   *
   * @param leaseId the lease
   * @param referenceDate the reference date (Stichtag); only charges due and payments dated on or
   *     before it count for balance and lines (decision 2026-12-01 rule 4)
   * @return empty if the lease doesn't exist or is a draft
   */
  public Optional<AccountStatementData> statement(long leaseId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    Optional<LeaseSummary> found = leases.findById(leaseId).filter(l -> !l.draft());
    if (found.isEmpty()) {
      return Optional.empty();
    }
    LeaseSummary lease = found.get();
    LocalDate day = dayWithinLease(lease, referenceDate);
    LedgerServiceImpl.Account account = ledger.account(leaseId, referenceDate);

    List<Charge> leaseCharges = charges.findByLease(leaseId);
    List<Payment> leasePayments = payments.findByLease(leaseId);
    Map<Long, List<PaymentAllocation>> byPayment =
        allocations.findByLease(leaseId).stream()
            .collect(Collectors.groupingBy(PaymentAllocation::getPaymentId));
    Map<Long, Charge> chargesById = new HashMap<>();
    leaseCharges.forEach(c -> chargesById.put(c.getId(), c));
    String payerIban =
        leasePayments.stream()
            .filter(p -> p.getPayerIban() != null)
            .max(Comparator.comparing(Payment::getPaymentDate).thenComparing(Payment::getId))
            .map(Payment::getPayerIban)
            .orElse(null);

    return Optional.of(
        new AccountStatementData(
            lease,
            partyNames(leaseId, day),
            components(leaseId, day),
            referenceDate,
            account.balance(),
            account.lines(),
            leaseCharges,
            leasePayments,
            byPayment,
            chargesById,
            allocation.order(),
            payerIban));
  }

  /** The reference date, or the lease's last day if it ended before, or its first day. */
  private static LocalDate dayWithinLease(LeaseSummary lease, LocalDate referenceDate) {
    if (lease.endDate() != null && lease.endDate().isBefore(referenceDate)) {
      return lease.endDate();
    }
    return referenceDate.isBefore(lease.startDate()) ? lease.startDate() : referenceDate;
  }

  /** Parties valid on the day, or the last ones before it. */
  private List<String> partyNames(long leaseId, LocalDate day) {
    List<LeasePartySummary> parties = leases.partiesOf(leaseId);
    List<LeasePartySummary> valid =
        parties.stream()
            .filter(p -> !p.validFrom().isAfter(day))
            .filter(p -> p.validTo() == null || !p.validTo().isBefore(day))
            .toList();
    if (valid.isEmpty()) {
      LocalDate lastEnd =
          parties.stream()
              .map(LeasePartySummary::validTo)
              .filter(Objects::nonNull)
              .max(LocalDate::compareTo)
              .orElse(null);
      valid = parties.stream().filter(p -> Objects.equals(p.validTo(), lastEnd)).toList();
    }
    List<Long> ids =
        valid.stream()
            .sorted(Comparator.comparing(LeasePartySummary::role))
            .map(LeasePartySummary::personId)
            .toList();
    Map<Long, PersonSummary> byId =
        persons.findByIds(ids).stream()
            .collect(Collectors.toMap(PersonSummary::id, Function.identity()));
    return ids.stream()
        .map(byId::get)
        .filter(Objects::nonNull)
        .map(PersonSummary::displayName)
        .toList();
  }

  private List<MonthlyRentComponent> components(long leaseId, LocalDate day) {
    return leases.rentComponentsFor(leaseId, YearMonth.from(day)).stream()
        .filter(c -> c.validWithinMonth().contains(day))
        .toList();
  }
}
