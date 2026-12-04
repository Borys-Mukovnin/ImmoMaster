package de.immomaster.admin.internal.deletion;

import de.immomaster.common.Money;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.LedgerService;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.settlement.SettlementLetterService;
import de.immomaster.settlement.SettlementLetterStatus;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolves the IDs of a proposal list for display. Names, leases and balances are read live from
 * their modules, because the deletion run itself must not hold personal data (spec 3.7).
 */
@Service
@Transactional(readOnly = true)
public class DeletionProposalQuery {

  private final PersonService persons;
  private final LeaseService leases;
  private final SettlementService settlements;
  private final SettlementLetterService letters;
  private final LedgerService ledger;
  private final Clock clock;

  DeletionProposalQuery(
      PersonService persons,
      LeaseService leases,
      SettlementService settlements,
      SettlementLetterService letters,
      LedgerService ledger,
      @Value("${immomaster.admin.retention.purge-zone}") String zone) {
    this.persons = persons;
    this.leases = leases;
    this.settlements = settlements;
    this.letters = letters;
    this.ledger = ledger;
    this.clock = Clock.system(ZoneId.of(zone));
  }

  /**
   * A person on the proposal list.
   *
   * @param personId the person
   * @param name the current name
   * @param dueSince the day the retention period ended
   * @param leases all leases of the person, newest first
   */
  public record Row(long personId, String name, LocalDate dueSince, List<LeaseRow> leases) {}

  /**
   * A lease of a person on the proposal list.
   *
   * @param id the lease
   * @param number the lease number
   * @param end the last day, null if it runs again
   * @param lastRelease the release day of the last settlement, null if there is none any more
   * @param credit what the tenant still gets back, null if nothing
   * @param missingLetters the settlement years without a stored letter; after the anonymization it
   *     can't be created with the tenant's name any more
   * @param included whether the lease is anonymized too; if not, another party is not due yet
   */
  public record LeaseRow(
      long id,
      String number,
      LocalDate end,
      LocalDate lastRelease,
      Money credit,
      List<Integer> missingLetters,
      boolean included) {}

  /**
   * Resolves proposals.
   *
   * @param proposals the proposals to show, e.g. one page
   * @return one row each, in the same order
   */
  public List<Row> rows(Collection<DeletionProposal> proposals) {
    Map<Long, String> names =
        persons.findByIds(proposals.stream().map(DeletionProposal::personId).toList()).stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));
    Map<Long, Map<Long, LeaseBalance>> balances = new HashMap<>();
    Map<Long, Map<Integer, Set<Long>>> missingLetters = new HashMap<>();
    return proposals.stream()
        .map(p ->
            new Row(
                p.personId(),
                names.getOrDefault(p.personId(), "Person " + p.personId()),
                p.dueSince(),
                leases.leasesOfPerson(p.personId()).stream()
                    .map(l -> leaseRow(l, p.leaseIds().contains(l.id()), balances, missingLetters))
                    .toList()))
        .toList();
  }

  private LeaseRow leaseRow(
      LeaseSummary lease,
      boolean included,
      Map<Long, Map<Long, LeaseBalance>> balances,
      Map<Long, Map<Integer, Set<Long>>> missingLetters) {
    List<Integer> yearsWithoutLetter = List.of();
    LocalDate lastRelease = null;
    Money credit = null;
    if (lease.propertyId() != null) {
      lastRelease = settlements.lastReleaseDate(lease.propertyId(), lease.term()).orElse(null);
      LeaseBalance balance =
          balances.computeIfAbsent(lease.propertyId(), this::balancesOf).get(lease.id());
      yearsWithoutLetter =
          missingLetters
              .computeIfAbsent(lease.propertyId(), this::leasesWithoutLetter)
              .entrySet()
              .stream()
              .filter(e -> e.getValue().contains(lease.id()))
              .map(Map.Entry::getKey)
              .toList();
      credit = balance != null && balance.balance().isPositive() ? balance.balance() : null;
    }
    return new LeaseRow(
        lease.id(),
        lease.leaseNumber(),
        lease.endDate(),
        lastRelease,
        credit,
        yearsWithoutLetter,
        included);
  }

  /** The leases without the letter of the current release, by settlement year. */
  private Map<Integer, Set<Long>> leasesWithoutLetter(long propertyId) {
    Map<Integer, Set<Long>> result = new TreeMap<>();
    for (SettlementPeriodSummary period : settlements.periodsOf(propertyId)) {
      result.put(
          period.year(),
          letters.letters(period.id()).stream()
              .filter(l -> !l.current())
              .map(SettlementLetterStatus::leaseId)
              .collect(Collectors.toSet()));
    }
    return result;
  }

  private Map<Long, LeaseBalance> balancesOf(long propertyId) {
    return ledger.balancesFor(propertyId, LocalDate.now(clock)).stream()
        .collect(Collectors.toMap(LeaseBalance::leaseId, b -> b));
  }
}
