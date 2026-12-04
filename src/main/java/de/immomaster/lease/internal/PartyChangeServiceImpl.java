package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.lease.LeasePartyData;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseType;
import de.immomaster.lease.PartyChangeService;
import de.immomaster.lease.PartyRole;
import de.immomaster.masterdata.PersonService;
import de.immomaster.masterdata.PersonSummary;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link PartyChangeService} on the lease aggregate. See the interface for the rules. */
@Service
class PartyChangeServiceImpl implements PartyChangeService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final ActiveLeases activeLeases;
  private final LeaseService leaseQueries;
  private final PersonService persons;
  private final ObjectProvider<SettlementLock> settlementLock;
  private final ApplicationEventPublisher events;
  private final EntityManager em;

  PartyChangeServiceImpl(
      ActiveLeases activeLeases,
      LeaseService leaseQueries,
      PersonService persons,
      ObjectProvider<SettlementLock> settlementLock,
      ApplicationEventPublisher events,
      EntityManager em) {
    this.activeLeases = activeLeases;
    this.leaseQueries = leaseQueries;
    this.persons = persons;
    this.settlementLock = settlementLock;
    this.events = events;
    this.em = em;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult addParty(
      long leaseId, long expectedVersion, LeasePartyData party, LocalDate validFrom) {
    Lease lease = activeLeases.loadForChange(leaseId, expectedVersion);
    if (party == null || party.personId() == null || party.role() == null) {
      throw new BusinessException("Bitte Person und Rolle wählen.");
    }
    if (validFrom == null) {
      throw new BusinessException("Bitte das Datum „gültig ab“ angeben.");
    }
    requireInTerm(lease, validFrom, "Das Datum „gültig ab“");
    // F-82: locked after the lease, in the same order as the deletion run. A run anonymizing the
    // person at the same moment is either seen here or waits for this transaction
    if (persons.lockForReference(List.of(party.personId())).stream()
        .allMatch(PersonSummary::anonymized)) {
      throw new BusinessException("Die gewählte Person existiert nicht.");
    }
    DateRange validity = new DateRange(validFrom, lease.getEndDate());
    Optional<LeaseParty> otherRole =
        lease.getParties().stream()
            .filter(p -> p.getPersonId().equals(party.personId()))
            .filter(p -> p.getPartyRole() != party.role())
            .filter(p -> !p.getValidFrom().isAfter(validFrom))
            .filter(p -> Objects.equals(effectiveEnd(lease, p), lease.getEndDate()))
            .findFirst();
    if (otherRole.isPresent() && otherRole.get().getValidFrom().equals(validFrom)) {
      otherRole.get().correctRole(party.role());
      return save(lease, validity);
    }
    otherRole.ifPresent(p -> p.endOn(validFrom.minusDays(1)));
    requireNoOverlap(lease, party.personId(), validity, null);
    lease.addParty(new LeaseParty(party.personId(), party.role(), validFrom, lease.getEndDate()));
    return save(lease, validity);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult changePartyEnd(
      long leaseId, long expectedVersion, long personId, LocalDate validFrom, LocalDate validTo) {
    Lease lease = activeLeases.loadForChange(leaseId, expectedVersion);
    LeaseParty party = find(lease, personId, validFrom);
    LocalDate newEnd = validTo == null ? lease.getEndDate() : validTo;
    LocalDate formerEnd = effectiveEnd(lease, party);
    if (Objects.equals(newEnd, formerEnd)) {
      throw new BusinessException("Das Ende ist unverändert. Es wurde nichts gespeichert.");
    }
    if (newEnd != null) {
      requireInTerm(lease, newEnd, "Das Datum „gültig bis“");
      if (newEnd.isBefore(validFrom)) {
        throw new BusinessException(
            "Das Datum „gültig bis“ darf nicht vor dem Beginn am "
                + validFrom.format(GERMAN_DATE)
                + " liegen.");
      }
    }
    requireNoOverlap(lease, personId, new DateRange(validFrom, newEnd), party);
    party.endOn(newEnd);
    requirePartyOnEveryDay(lease);
    return save(lease, between(formerEnd, newEnd));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public LeaseSaveResult removeParty(
      long leaseId, long expectedVersion, long personId, LocalDate validFrom) {
    Lease lease = activeLeases.loadForChange(leaseId, expectedVersion);
    LeaseParty party = find(lease, personId, validFrom);
    DateRange affected = new DateRange(validFrom, effectiveEnd(lease, party));
    lease.removeParty(party);
    requirePartyOnEveryDay(lease);
    return save(lease, affected);
  }

  private static LeaseParty find(Lease lease, long personId, LocalDate validFrom) {
    return lease.getParties().stream()
        .filter(p -> p.getPersonId() == personId && p.getValidFrom().equals(validFrom))
        .findFirst()
        .orElseThrow(
            () -> new BusinessException("Die Vertragspartei gehört nicht zu diesem Vertrag."));
  }

  /** The last day as a party; a party can be recorded beyond a lease end that was set later. */
  private static LocalDate effectiveEnd(Lease lease, LeaseParty party) {
    LocalDate leaseEnd = lease.getEndDate();
    LocalDate validTo = party.getValidTo();
    return leaseEnd != null && (validTo == null || validTo.isAfter(leaseEnd)) ? leaseEnd : validTo;
  }

  private LeaseSaveResult save(Lease lease, DateRange affected) {
    em.flush();
    LeaseSummary summary = leaseQueries.findById(lease.getId()).orElseThrow();
    if (summary.propertyId() != null) {
      settlementLock
          .getIfAvailable(SettlementLock::none)
          .assertNotLocked(summary.propertyId(), affected);
    }
    events.publishEvent(
        new LeaseChangedEvent(lease.getId(), summary.propertyId(), affected.start()));
    return new LeaseSaveResult(summary, lease.getVersion(), hints(lease, affected.start()));
  }

  private static List<String> hints(Lease lease, LocalDate from) {
    List<String> hints = new ArrayList<>();
    firstDayWithout(lease, from, p -> p.getPartyRole() == PartyRole.MAIN_TENANT)
        .ifPresent(day ->
            hints.add(
                "Ab dem "
                    + day.format(GERMAN_DATE)
                    + " gibt es keinen Hauptmieter. Wird ein Mitmieter Hauptmieter, bitte die Person ab"
                    + " diesem Tag mit der neuen Rolle erfassen."));
    if (lease.getLeaseType() == LeaseType.RESIDENTIAL) {
      hints.add(
          "Die Zahl der Personen im Haushalt ist unverändert. Falls sie sich auch ändert, bitte"
              + " eine „Änderung ab Datum“ erfassen.");
    }
    return hints;
  }

  private static void requireInTerm(Lease lease, LocalDate day, String field) {
    if (!new DateRange(lease.getStartDate(), lease.getEndDate()).contains(day)) {
      throw new BusinessException(
          field
              + " muss innerhalb der Vertragslaufzeit liegen ("
              + lease.getStartDate().format(GERMAN_DATE)
              + " bis "
              + (lease.getEndDate() == null
                  ? "unbefristet"
                  : lease.getEndDate().format(GERMAN_DATE))
              + ").");
    }
  }

  /** {@code self} is the entry being changed, or null for a new one. */
  private void requireNoOverlap(Lease lease, long personId, DateRange validity, LeaseParty self) {
    lease.getParties().stream()
        .filter(p -> p != self && p.getPersonId() == personId)
        .map(p -> new DateRange(p.getValidFrom(), p.getValidTo()))
        .filter(validity::overlaps)
        .findFirst()
        .ifPresent(other -> {
          throw new BusinessException(
              persons.findById(personId).map(PersonSummary::displayName).orElse("Die Person")
                  + " ist in diesem Zeitraum schon Vertragspartei (ab "
                  + other.start().format(GERMAN_DATE)
                  + ").");
        });
  }

  private static void requirePartyOnEveryDay(Lease lease) {
    firstDayWithout(lease, lease.getStartDate(), p -> true)
        .ifPresent(day -> {
          throw new BusinessException(
              "Ab dem "
                  + day.format(GERMAN_DATE)
                  + " hätte der Vertrag keine Vertragspartei. Bitte zuerst die neue Partei erfassen"
                  + " oder den Vertrag beenden.");
        });
  }

  /**
   * The first day from {@code from} to the lease end without a matching party (BR-02), found by
   * walking through the parties by start.
   */
  private static Optional<LocalDate> firstDayWithout(
      Lease lease, LocalDate from, Predicate<LeaseParty> matching) {
    LocalDate next = from;
    for (LeaseParty party :
        lease.getParties().stream()
            .filter(matching)
            .sorted(Comparator.comparing(LeaseParty::getValidFrom))
            .toList()) {
      if (party.getValidFrom().isAfter(next)) {
        break;
      }
      if (party.getValidTo() == null) {
        return Optional.empty();
      }
      if (!party.getValidTo().isBefore(next)) {
        next = party.getValidTo().plusDays(1);
      }
    }
    return lease.getEndDate() == null || !next.isAfter(lease.getEndDate())
        ? Optional.of(next)
        : Optional.empty();
  }

  /** The days between two different ends ({@code null} = open): the earlier one is excluded. */
  private static DateRange between(LocalDate formerEnd, LocalDate newEnd) {
    if (formerEnd == null) {
      return DateRange.from(newEnd.plusDays(1));
    }
    if (newEnd == null) {
      return DateRange.from(formerEnd.plusDays(1));
    }
    return formerEnd.isBefore(newEnd)
        ? DateRange.of(formerEnd.plusDays(1), newEnd)
        : DateRange.of(newEnd.plusDays(1), formerEnd);
  }
}
