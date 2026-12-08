package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.lease.DepositDetails;
import de.immomaster.lease.DepositService;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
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

  private final LeaseAccounts accounts;
  private final ChargeRepository charges;
  private final PaymentRepository payments;
  private final PaymentAllocationRepository allocations;
  private final AllocationService allocation;
  private final LeaseService leases;
  private final PersonService persons;
  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final DepositService deposits;

  AccountStatementQuery(
      LeaseAccounts accounts,
      ChargeRepository charges,
      PaymentRepository payments,
      PaymentAllocationRepository allocations,
      AllocationService allocation,
      LeaseService leases,
      PersonService persons,
      PropertyService properties,
      RentalUnitService rentalUnits,
      DepositService deposits) {
    this.accounts = accounts;
    this.charges = charges;
    this.payments = payments;
    this.allocations = allocations;
    this.allocation = allocation;
    this.leases = leases;
    this.persons = persons;
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.deposits = deposits;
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
    LocalDate day = LeaseDay.within(lease, referenceDate);
    LeaseAccounts.Account account = accounts.account(leaseId, referenceDate);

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
            Optional.ofNullable(lease.propertyId())
                .flatMap(properties::findById)
                .map(PropertySummary::name)
                .orElse(null),
            units(leaseId, referenceDate),
            deposit(leaseId),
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

  /** The units the lease holds on the date, ordered by rental unit ID. */
  private List<RentalUnitSummary> units(long leaseId, LocalDate date) {
    return rentalUnits.findByIds(leases.rentalUnitIdsOf(leaseId, date)).stream()
        .sorted(Comparator.comparing(RentalUnitSummary::id))
        .toList();
  }

  /** The agreed deposit; {@code null} if none is recorded. */
  private Money deposit(long leaseId) {
    return deposits.deposit(leaseId).map(DepositDetails::amount).orElse(null);
  }

  /** Parties valid on the day, or the last ones before it. */
  private List<String> partyNames(long leaseId, LocalDate day) {
    List<Long> ids = LeaseDay.personIds(leases.partiesOf(leaseId), day);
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
