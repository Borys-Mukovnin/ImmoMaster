package de.immomaster.admin.internal.deletion;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import de.immomaster.lease.EndedLeaseParties;
import de.immomaster.lease.LeaseAnonymizationService;
import de.immomaster.lease.LeasePartySummary;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.ledger.LedgerService;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import de.immomaster.settlement.SettlementService;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Finds the former tenants whose personal data is due for anonymization (F-82, E-11, spec 3.7).
 *
 * <p>A person is due if <b>all</b> their leases have ended, were settled and have no open
 * settlement period, nothing is owed on any of them, and the retention period has passed since the
 * latest of all lease ends and settlement releases. A remaining credit does not block, because the
 * ledger can't book refunds in R1 ({@code
 * docs/decisions/2026-12-04-admin-deletion-credit-does-not-block.md}); the proposal list shows it
 * and asks to check the refund.
 *
 * <p>The end of the lease counts, not the day a person left it. So a co-tenant who moved out of a
 * lease that others continue is not due until that lease has ended and is settled (E-11:
 * "Vertragsende"); their payments and settlements belong to the running lease.
 *
 * <p>A person whose anonymization the administrator postponed is not due until the follow-up date
 * (UC-15).
 */
@Component
class DueTenants {

  static final String RETENTION_MONTHS = "admin.retention.person-months";

  private final LeaseAnonymizationService endedLeases;
  private final LeaseService leases;
  private final PersonService persons;
  private final SettlementService settlements;
  private final LedgerService ledger;
  private final SystemParameters parameters;
  private final DeletionPostponementRepository postponements;

  DueTenants(
      LeaseAnonymizationService endedLeases,
      LeaseService leases,
      PersonService persons,
      SettlementService settlements,
      LedgerService ledger,
      SystemParameters parameters,
      DeletionPostponementRepository postponements) {
    this.endedLeases = endedLeases;
    this.leases = leases;
    this.persons = persons;
    this.settlements = settlements;
    this.ledger = ledger;
    this.parameters = parameters;
    this.postponements = postponements;
  }

  /**
   * Returns who is due on a day.
   *
   * @param today the day of the detection
   * @return longest due first
   * @throws BusinessException if the retention parameter is missing or not a positive whole number
   */
  List<DeletionProposal> find(LocalDate today) {
    return find(today, personId -> true);
  }

  /**
   * Checks again who of the given persons is due, before they are anonymized. Their leases are
   * included only if no party is left who is neither among the due ones nor already anonymized, so
   * a person who became due in the meantime is not touched without confirmation.
   *
   * @param personIds the persons to check
   * @param today the day of the check
   * @return those who are still due, longest due first
   * @throws BusinessException as in {@link #find(LocalDate)}
   */
  List<DeletionProposal> findAmong(Set<Long> personIds, LocalDate today) {
    return find(today, personIds::contains);
  }

  /**
   * Checks, after the run has anonymized and locked them, that the given persons and their leases
   * still meet the rule of {@link #findAmong}. Someone may have added one of them to a lease since
   * the first check, also to an ended one, which {@link LeaseAnonymizationService#hasActiveLease}
   * doesn't see. Then the person may not be due any more, or a lease that now has only anonymized
   * parties would keep their data, and no later run would find it. Someone may also have added
   * another person to one of the run's leases, which then must not be anonymized yet.
   *
   * @param personIds the persons anonymized by the run
   * @param leaseIds the leases anonymized by the run
   * @param today the day of the run
   * @return true if every person is still due, every party of the run's leases is among them or
   *     anonymized, and no ended lease of theirs is left with only anonymized parties
   * @throws BusinessException as in {@link #find(LocalDate)}
   */
  boolean stillDueAfterLock(Set<Long> personIds, Set<Long> leaseIds, LocalDate today) {
    if (personIds.isEmpty()) {
      return true;
    }
    // The run's leases are locked, so their parties read here are the committed ones.
    Set<Long> partiesOfRun =
        leaseIds.stream()
            .flatMap(id -> leases.partiesOf(id).stream())
            .map(LeasePartySummary::personId)
            .filter(id -> !personIds.contains(id))
            .collect(Collectors.toSet());
    if (!partiesOfRun.isEmpty()
        && !persons.findByIds(partiesOfRun).stream()
            .filter(PersonSummary::anonymized)
            .map(PersonSummary::id)
            .collect(Collectors.toSet())
            .containsAll(partiesOfRun)) {
      return false;
    }
    int months = retentionMonths();
    if (!personIds.stream().allMatch(id -> dueSince(id, today, months).isPresent())) {
      return false;
    }
    // The run's own leases are anonymized now and not listed any more. A listed lease with one of
    // the persons as a party must still wait for another party, as in find().
    List<EndedLeaseParties> ended =
        endedLeases.endedLeases(today).stream()
            .filter(e -> e.partyPersonIds().stream().anyMatch(personIds::contains))
            .toList();
    Set<Long> others =
        ended.stream()
            .flatMap(e -> e.partyPersonIds().stream())
            .filter(id -> !personIds.contains(id))
            .collect(Collectors.toSet());
    Set<Long> doneWith =
        persons.findByIds(others).stream()
            .filter(PersonSummary::anonymized)
            .map(PersonSummary::id)
            .collect(Collectors.toCollection(HashSet::new));
    doneWith.addAll(personIds);
    return ended.stream().noneMatch(e -> doneWith.containsAll(e.partyPersonIds()));
  }

  private List<DeletionProposal> find(LocalDate today, Predicate<Long> candidate) {
    int months = retentionMonths();
    List<EndedLeaseParties> ended = endedLeases.endedLeases(today);
    Set<Long> parties =
        ended.stream().flatMap(e -> e.partyPersonIds().stream()).collect(Collectors.toSet());
    Set<Long> anonymized =
        persons.findByIds(parties).stream()
            .filter(PersonSummary::anonymized)
            .map(PersonSummary::id)
            .collect(Collectors.toSet());

    // Postponed persons count as not due, so a lease they share with others waits for them too.
    Set<Long> postponed =
        postponements.findByFollowUpDateAfterOrderByFollowUpDateAscPersonIdAsc(today).stream()
            .map(DeletionPostponement::getPersonId)
            .collect(Collectors.toSet());

    Map<Long, LocalDate> due = new TreeMap<>();
    for (Long personId : parties) {
      if (candidate.test(personId)
          && !anonymized.contains(personId)
          && !postponed.contains(personId)) {
        dueSince(personId, today, months).ifPresent(day -> due.put(personId, day));
      }
    }

    // A lease also holds data of its other parties (e.g. payments), so it waits for the last one.
    Set<Long> dueOrAnonymized = new HashSet<>(anonymized);
    dueOrAnonymized.addAll(due.keySet());
    List<EndedLeaseParties> complete =
        ended.stream().filter(e -> dueOrAnonymized.containsAll(e.partyPersonIds())).toList();
    return due.entrySet().stream()
        .map(e -> new DeletionProposal(e.getKey(), leaseIdsOf(e.getKey(), complete), e.getValue()))
        .sorted(
            Comparator.comparing(DeletionProposal::dueSince)
                .thenComparing(DeletionProposal::personId))
        .toList();
  }

  private static List<Long> leaseIdsOf(long personId, List<EndedLeaseParties> leases) {
    return leases.stream()
        .filter(e -> e.partyPersonIds().contains(personId))
        .map(e -> e.lease().id())
        .sorted()
        .toList();
  }

  private Optional<LocalDate> dueSince(long personId, LocalDate today, int months) {
    // Also covers drafts, which leasesOfPerson leaves out.
    if (endedLeases.hasActiveLease(personId, today)) {
      return Optional.empty();
    }
    List<LeaseSummary> all = leases.leasesOfPerson(personId);
    LocalDate latest = null;
    for (LeaseSummary lease : all) {
      Optional<LocalDate> trigger = retentionStart(lease, today);
      if (trigger.isEmpty()) {
        return Optional.empty();
      }
      latest = latest == null || trigger.get().isAfter(latest) ? trigger.get() : latest;
    }
    return Optional.ofNullable(latest)
        .map(day -> day.plusMonths(months))
        .filter(day -> !day.isAfter(today))
        .filter(day -> all.stream().allMatch(l -> ledger.arrearsFor(l.id(), today).isEmpty()));
  }

  /** The later of lease end and last release; empty if the lease runs or is not fully settled. */
  private Optional<LocalDate> retentionStart(LeaseSummary lease, LocalDate today) {
    LocalDate end = lease.endDate();
    if (end == null || end.isAfter(today) || lease.propertyId() == null) {
      return Optional.empty();
    }
    if (settlements.hasOpenPeriod(lease.propertyId(), lease.term())) {
      return Optional.empty();
    }
    return settlements
        .lastReleaseDate(lease.propertyId(), lease.term())
        .map(release -> release.isAfter(end) ? release : end);
  }

  private int retentionMonths() {
    String value = parameters.find(RETENTION_MONTHS).map(String::trim).orElse("");
    if (!value.matches("[1-9][0-9]{0,3}")) {
      throw new BusinessException(
          "Der Systemparameter "
              + RETENTION_MONTHS
              + " muss eine ganze Zahl ab 1 sein. Es wurde nichts ermittelt.");
    }
    return Integer.parseInt(value);
  }
}
