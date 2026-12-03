package de.immomaster.ledger.internal;

import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leases to choose from when a payment is recorded or assigned (F-21, UC-07 step 2), and the
 * account of the chosen lease afterwards (step 5). Drafts are never offered.
 */
@Service
@Transactional(readOnly = true)
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
public class LeaseOptions {

  private static final int MAX_PERSONS = 20;

  private final PaymentService payments;
  private final LeaseService leases;
  private final PersonService persons;
  private final PropertyService properties;
  private final LedgerService ledger;

  LeaseOptions(
      PaymentService payments,
      LeaseService leases,
      PersonService persons,
      PropertyService properties,
      LedgerService ledger) {
    this.payments = payments;
    this.leases = leases;
    this.persons = persons;
    this.properties = properties;
    this.ledger = ledger;
  }

  /**
   * The leases the system suggests (see {@link PaymentService#suggestLeases}).
   *
   * @return the suggestions, empty if nothing matches
   */
  public List<LeaseOption> suggested(String payerIban, String remittanceInfo, LocalDate date) {
    return payments.suggestLeases(payerIban, remittanceInfo, date).stream()
        .flatMap(s ->
            leases.findById(s.leaseId()).map(lease -> option(lease, date, s.reason())).stream())
        .toList();
  }

  /**
   * Searches leases by lease number, otherwise by the name of a party.
   *
   * @param query lease number or (part of) a name; blank finds nothing
   * @return the leases found, ended ones included
   */
  public List<LeaseOption> search(String query, LocalDate date) {
    if (query == null || query.isBlank()) {
      return List.of();
    }
    Optional<LeaseSummary> byNumber = leases.findByLeaseNumber(query);
    if (byNumber.isPresent()) {
      return byNumber.filter(l -> !l.draft()).map(l -> option(l, date, null)).stream().toList();
    }
    Map<Long, LeaseSummary> found = new LinkedHashMap<>();
    for (PersonSummary person : persons.search(query, MAX_PERSONS)) {
      leases.leasesOfPerson(person.id()).forEach(lease -> found.putIfAbsent(lease.id(), lease));
    }
    return found.values().stream()
        .filter(lease -> !lease.draft())
        .map(lease -> option(lease, date, null))
        .toList();
  }

  /**
   * One lease as an option.
   *
   * @return the option, empty if the lease doesn't exist or is a draft
   */
  public Optional<LeaseOption> find(long leaseId, LocalDate date) {
    return leases.findById(leaseId).filter(l -> !l.draft()).map(l -> option(l, date, null));
  }

  /**
   * Balance and arrears of a lease, to show the effect of a saved payment (UC-07 step 5). Before
   * the lease starts they are as of its first day (the first rent is often paid earlier).
   *
   * @return the balance, empty if the lease has no account at that date
   */
  public Optional<LeaseBalance> balance(long leaseId, LocalDate referenceDate) {
    return leases
        .findById(leaseId)
        .filter(lease -> lease.propertyId() != null)
        .flatMap(lease ->
            ledger
                .balancesFor(
                    lease.propertyId(),
                    lease.startDate().isAfter(referenceDate) ? lease.startDate() : referenceDate)
                .stream()
                .filter(b -> b.leaseId() == leaseId)
                .findFirst());
  }

  private LeaseOption option(LeaseSummary lease, LocalDate date, LeaseSuggestion.Reason reason) {
    List<LeasePartySummary> all = leases.partiesOf(lease.id());
    List<LeasePartySummary> onDate = all.stream().filter(p -> p.validity().contains(date)).toList();
    List<Long> personIds =
        (onDate.isEmpty() ? all : onDate)
            .stream().map(LeasePartySummary::personId).distinct().toList();
    String tenants =
        persons.findByIds(personIds).stream()
            .map(PersonSummary::displayName)
            .collect(Collectors.joining(", "));
    String property =
        Optional.ofNullable(lease.propertyId())
            .flatMap(properties::findById)
            .map(PropertySummary::name)
            .orElse("");
    return new LeaseOption(
        lease.id(),
        lease.leaseNumber(),
        tenants,
        property,
        lease.startDate(),
        lease.endDate(),
        reason);
  }
}
