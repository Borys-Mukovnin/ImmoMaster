package de.immomaster.admin.internal.deletion;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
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
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resolves the IDs of a proposal list for display. Names, leases and balances are read live from
 * their modules, because the deletion run itself must not hold personal data (spec 3.7).
 *
 * <p>Deliberately without a transaction of its own: a failing letter check would mark it for
 * rollback, and the administrator could neither confirm nor discard the run any more.
 */
@Service
public class DeletionProposalQuery {

  private static final Logger log = LoggerFactory.getLogger(DeletionProposalQuery.class);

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
  public record Row(long personId, String name, LocalDate dueSince, List<LeaseRow> leases) {

    /** Whether the administrator should check something before confirming. */
    public boolean needsCheck() {
      return leases.stream()
          .anyMatch(l ->
              l.credit() != null
                  || !l.missingLetters().isEmpty()
                  || !l.uncheckedLetters().isEmpty());
    }
  }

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
   * @param uncheckedLetters the settlement years whose letters could not be checked
   * @param included whether the lease is anonymized too; if not, another party is not due yet
   */
  public record LeaseRow(
      long id,
      String number,
      LocalDate end,
      LocalDate lastRelease,
      Money credit,
      List<Integer> missingLetters,
      List<Integer> uncheckedLetters,
      boolean included) {}

  /**
   * Resolves proposals.
   *
   * @param proposals the proposals to show
   * @return one row each, in the same order
   */
  public List<Row> rows(Collection<DeletionProposal> proposals) {
    Map<Long, String> names =
        persons.findByIds(proposals.stream().map(DeletionProposal::personId).toList()).stream()
            .collect(Collectors.toMap(PersonSummary::id, PersonSummary::displayName));
    Lookups lookups = new Lookups();
    return proposals.stream()
        .map(p ->
            new Row(
                p.personId(),
                names.getOrDefault(p.personId(), "Person " + p.personId()),
                p.dueSince(),
                leases.leasesOfPerson(p.personId()).stream()
                    .map(l -> leaseRow(l, p.leaseIds().contains(l.id()), lookups))
                    .toList()))
        .toList();
  }

  private LeaseRow leaseRow(LeaseSummary lease, boolean included, Lookups lookups) {
    LocalDate lastRelease = null;
    Money credit = null;
    List<Integer> missing = new ArrayList<>();
    List<Integer> unchecked = new ArrayList<>();
    if (lease.propertyId() != null) {
      lastRelease = settlements.lastReleaseDate(lease.propertyId(), lease.term()).orElse(null);
      LeaseBalance balance = lookups.balances(lease.propertyId()).get(lease.id());
      credit = balance != null && balance.balance().isPositive() ? balance.balance() : null;
      for (SettlementPeriodSummary period : lookups.periods(lease.propertyId())) {
        if (period.period().overlaps(lease.term())) {
          Optional<Set<Long>> withoutLetter = lookups.leasesWithoutLetter(period.id());
          if (withoutLetter.isEmpty()) {
            unchecked.add(period.year());
          } else if (withoutLetter.get().contains(lease.id())) {
            missing.add(period.year());
          }
        }
      }
    }
    return new LeaseRow(
        lease.id(),
        lease.leaseNumber(),
        lease.endDate(),
        lastRelease,
        credit,
        missing,
        unchecked,
        included);
  }

  /** Data of properties and periods, loaded once per list: several persons share them. */
  private final class Lookups {

    private final Map<Long, Map<Long, LeaseBalance>> balances = new HashMap<>();
    private final Map<Long, List<SettlementPeriodSummary>> periods = new HashMap<>();
    private final Map<Long, Optional<Set<Long>>> withoutLetter = new HashMap<>();

    Map<Long, LeaseBalance> balances(long propertyId) {
      return balances.computeIfAbsent(
          propertyId,
          id ->
              ledger.balancesFor(id, LocalDate.now(clock)).stream()
                  .collect(Collectors.toMap(LeaseBalance::leaseId, b -> b)));
    }

    List<SettlementPeriodSummary> periods(long propertyId) {
      return periods.computeIfAbsent(
          propertyId,
          id ->
              settlements.periodsOf(id).stream()
                  .sorted(Comparator.comparingInt(SettlementPeriodSummary::year))
                  .toList());
    }

    /**
     * The leases without the letter of the period's current release; empty if that can't be found
     * out. Settlement also recalculates the costs of the period for this, which fails if e.g. the
     * property's fuel was changed since.
     */
    Optional<Set<Long>> leasesWithoutLetter(long periodId) {
      return withoutLetter.computeIfAbsent(
          periodId,
          id -> {
            try {
              return Optional.of(
                  letters.letters(id).stream()
                      .filter(l -> !l.current())
                      .map(SettlementLetterStatus::leaseId)
                      .collect(Collectors.toSet()));
            } catch (BusinessException | IllegalStateException e) {
              log.warn("Letters of settlement period {} could not be checked", id, e);
              return Optional.empty();
            }
          });
    }
  }
}
