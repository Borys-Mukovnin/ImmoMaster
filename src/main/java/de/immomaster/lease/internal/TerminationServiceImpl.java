package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.lease.LeaseChangedEvent;
import de.immomaster.lease.LeaseSaveResult;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseStatus;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.LeaseTerminatedEvent;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.PlannedOccupancy;
import de.immomaster.lease.TerminatingParty;
import de.immomaster.lease.TerminationData;
import de.immomaster.lease.TerminationProposal;
import de.immomaster.lease.TerminationService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link TerminationService} on the lease aggregate. See the interface for the rules.
 *
 * <p>{@link SettlementLock} comes from the settlement module; until its bean exists, nothing is
 * locked (same as {@link LeaseWriteServiceImpl}).
 */
@Service
class TerminationServiceImpl implements TerminationService {

  private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  private final ActiveLeases activeLeases;
  private final LeaseService leaseQueries;
  private final OccupancyService occupancy;
  private final ObjectProvider<SettlementLock> settlementLock;
  private final ApplicationEventPublisher events;
  private final EntityManager em;
  private final Clock clock;

  TerminationServiceImpl(
      ActiveLeases activeLeases,
      LeaseService leaseQueries,
      OccupancyService occupancy,
      ObjectProvider<SettlementLock> settlementLock,
      ApplicationEventPublisher events,
      EntityManager em,
      ObjectProvider<Clock> clock) {
    this.activeLeases = activeLeases;
    this.leaseQueries = leaseQueries;
    this.occupancy = occupancy;
    this.settlementLock = settlementLock;
    this.events = events;
    this.em = em;
    this.clock = clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin")));
  }

  @Override
  @Transactional(readOnly = true)
  public TerminationProposal proposeEndDate(
      long leaseId, LocalDate receivedOn, TerminatingParty terminatedBy) {
    Objects.requireNonNull(receivedOn, "receivedOn");
    Objects.requireNonNull(terminatedBy, "terminatedBy");
    Lease lease = find(leaseId);
    return TerminationDates.propose(
        lease.getStartDate(), lease.getLeaseType(), receivedOn, terminatedBy);
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public LeaseSaveResult terminate(long leaseId, long expectedVersion, TerminationData data) {
    Lease lease = activeLeases.loadForChange(leaseId, expectedVersion);
    check(lease, data);
    LocalDate formerEnd = lease.getEndDate();
    LocalDate newEnd = data.endDate();
    if (data.receivedOn().equals(lease.getTerminationReceivedOn())
        && data.terminatedBy() == lease.getTerminatingParty()
        && newEnd.equals(formerEnd)) {
      throw new BusinessException("Die Kündigung ist unverändert. Es wurde nichts gespeichert.");
    }
    Long propertyId = leaseQueries.findById(leaseId).orElseThrow().propertyId();

    DateRange changed = null;
    if (!newEnd.equals(formerEnd)) {
      changed = changedDays(formerEnd, newEnd);
      if (propertyId != null) {
        settlementLock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, changed);
      }
      if (formerEnd != null && newEnd.isAfter(formerEnd)) {
        occupancy.checkOccupancy(leaseId, planned(lease, formerEnd, newEnd));
      }
    }
    lease.terminate(data.receivedOn(), data.terminatedBy(), newEnd);
    em.flush();

    if (changed != null) {
      events.publishEvent(new LeaseChangedEvent(leaseId, propertyId, changed.start()));
    }
    events.publishEvent(
        new LeaseTerminatedEvent(
            leaseId, propertyId, data.terminatedBy(), data.receivedOn(), newEnd));
    LeaseSummary summary = leaseQueries.findById(leaseId).orElseThrow();
    return new LeaseSaveResult(summary, lease.getVersion(), warnings(lease, data));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<TerminationData> terminationOf(long leaseId) {
    return Optional.ofNullable(em.find(Lease.class, leaseId))
        .filter(l -> l.getTerminationReceivedOn() != null)
        .map(l ->
            new TerminationData(
                l.getTerminationReceivedOn(), l.getTerminatingParty(), l.getEndDate()));
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<LeaseStatus> statusOf(long leaseId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    return Optional.ofNullable(em.find(Lease.class, leaseId)).map(l -> l.statusOn(referenceDate));
  }

  private Lease find(long leaseId) {
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null) {
      throw new BusinessException("Der Mietvertrag existiert nicht.");
    }
    return lease;
  }

  private static void check(Lease lease, TerminationData data) {
    if (data == null || data.receivedOn() == null) {
      throw new BusinessException("Bitte das Datum des Kündigungszugangs angeben.");
    }
    if (data.terminatedBy() == null) {
      throw new BusinessException("Bitte angeben, wer gekündigt hat.");
    }
    if (data.endDate() == null) {
      throw new BusinessException("Bitte das Vertragsende angeben.");
    }
    if (data.endDate().isBefore(lease.getStartDate())) {
      throw new BusinessException(
          "Das Vertragsende darf nicht vor dem Vertragsbeginn ("
              + lease.getStartDate().format(GERMAN_DATE)
              + ") liegen.");
    }
    if (data.endDate().isBefore(data.receivedOn())) {
      throw new BusinessException(
          "Das Vertragsende darf nicht vor dem Zugang der Kündigung liegen.");
    }
    LocalDate latestStart = latestPartStart(lease);
    if (latestStart.isAfter(data.endDate())) {
      throw new BusinessException(
          "Am "
              + latestStart.format(GERMAN_DATE)
              + " beginnen noch Konditionen, Einheiten oder Vertragsparteien dieses Vertrags."
              + " Das Vertragsende darf nicht davor liegen.");
    }
  }

  /** The latest start of a condition period, lease unit or party. */
  private static LocalDate latestPartStart(Lease lease) {
    LocalDate latest = lease.getStartDate();
    List<LocalDate> starts = new ArrayList<>();
    lease.getConditionPeriods().forEach(cp -> starts.add(cp.getValidFrom()));
    lease.getLeaseUnits().forEach(u -> starts.add(u.getValidFrom()));
    lease.getParties().forEach(p -> starts.add(p.getValidFrom()));
    for (LocalDate start : starts) {
      if (start.isAfter(latest)) {
        latest = start;
      }
    }
    return latest;
  }

  /** The days whose figures change when the end moves; open-ended if the lease had no end. */
  private static DateRange changedDays(LocalDate formerEnd, LocalDate newEnd) {
    if (formerEnd == null) {
      return new DateRange(newEnd.plusDays(1), null);
    }
    LocalDate first = formerEnd.isBefore(newEnd) ? formerEnd : newEnd;
    LocalDate last = formerEnd.isBefore(newEnd) ? newEnd : formerEnd;
    return new DateRange(first.plusDays(1), last);
  }

  /** The lease units as they will be stored after the end moved, for the occupancy check. */
  private static List<PlannedOccupancy> planned(
      Lease lease, LocalDate formerEnd, LocalDate newEnd) {
    return lease.getLeaseUnits().stream()
        .map(u ->
            new PlannedOccupancy(
                u.getRentalUnitId(),
                u.getShare(),
                new DateRange(
                    u.getValidFrom(), Lease.followEnd(u.getValidTo(), formerEnd, newEnd))))
        .toList();
  }

  /** Warnings for an end before the statutory end and for a receipt after today. */
  private List<String> warnings(Lease lease, TerminationData data) {
    List<String> warnings = new ArrayList<>();
    TerminationProposal proposal =
        TerminationDates.propose(
            lease.getStartDate(), lease.getLeaseType(), data.receivedOn(), data.terminatedBy());
    if (data.endDate().isBefore(proposal.endDate())) {
      warnings.add(
          "Das Vertragsende liegt vor dem Ende nach § 573c BGB ("
              + proposal.endDate().format(GERMAN_DATE)
              + "). Bitte prüfen, ob eine Vereinbarung dafür vorliegt.");
    }
    if (data.receivedOn().isAfter(LocalDate.now(clock))) {
      warnings.add(
          "Der Zugang der Kündigung liegt in der Zukunft. Bis zum "
              + data.receivedOn().format(GERMAN_DATE)
              + " bleibt der Vertrag „aktiv“.");
    }
    return warnings;
  }
}
