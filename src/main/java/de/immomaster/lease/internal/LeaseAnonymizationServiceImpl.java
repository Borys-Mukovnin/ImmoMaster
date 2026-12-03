package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.EndedLeaseParties;
import de.immomaster.lease.LeaseAnonymizationService;
import de.immomaster.lease.LeaseAnonymizedEvent;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.masterdata.RentalUnitService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.stream.IntStream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link LeaseAnonymizationService} on the lease aggregate. */
@Service
@Transactional(readOnly = true)
class LeaseAnonymizationServiceImpl implements LeaseAnonymizationService {

  private final EntityManager em;
  private final RentalUnitService rentalUnits;
  private final ApplicationEventPublisher events;

  LeaseAnonymizationServiceImpl(
      EntityManager em, RentalUnitService rentalUnits, ApplicationEventPublisher events) {
    this.em = em;
    this.rentalUnits = rentalUnits;
    this.events = events;
  }

  @Override
  public List<EndedLeaseParties> endedLeases(LocalDate endedOnOrBefore) {
    Objects.requireNonNull(endedOnOrBefore, "endedOnOrBefore");
    List<Lease> ended =
        em
            .createQuery(
                "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.parties"
                    + " WHERE l.draft = false AND l.anonymizedOn IS NULL"
                    + " AND l.endDate IS NOT NULL AND l.endDate <= :date",
                Lease.class)
            .setParameter("date", endedOnOrBefore)
            .getResultList()
            .stream()
            .sorted(Comparator.comparing(Lease::getEndDate).thenComparing(Lease::getId))
            .toList();
    if (ended.isEmpty()) {
      return List.of();
    }
    // Loads the lease units of all ended leases in one query (two bags can't be fetched at once),
    // so the summaries need no query per lease.
    em.createQuery(
            "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.leaseUnits WHERE l IN :leases",
            Lease.class)
        .setParameter("leases", ended)
        .getResultList();
    List<LeaseSummary> summaries = LeaseServiceImpl.summaries(ended, rentalUnits);
    return IntStream.range(0, ended.size())
        .mapToObj(i ->
            new EndedLeaseParties(
                summaries.get(i),
                ended.get(i).getParties().stream()
                    .map(LeaseParty::getPersonId)
                    .distinct()
                    .sorted()
                    .toList()))
        .toList();
  }

  @Override
  public boolean hasActiveLease(long personId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    DateRange fromReference = DateRange.from(referenceDate);
    return em.createQuery(
            "SELECT p FROM LeaseParty p JOIN FETCH p.lease WHERE p.personId = :person",
            LeaseParty.class)
        .setParameter("person", personId)
        .getResultStream()
        .anyMatch(p -> {
          Lease lease = p.getLease();
          return new DateRange(p.getValidFrom(), p.getValidTo())
              .intersection(new DateRange(lease.getStartDate(), lease.getEndDate()))
              .filter(asParty -> asParty.overlaps(fromReference))
              .isPresent();
        });
  }

  @Override
  @Transactional
  @PreAuthorize("hasRole('ADMIN')")
  public boolean anonymizeLease(long leaseId, LocalDate anonymizedOn) {
    Objects.requireNonNull(anonymizedOn, "anonymizedOn");
    // Row lock: a second, concurrent run waits and then sees the lease as anonymized.
    Lease lease = em.find(Lease.class, leaseId, LockModeType.PESSIMISTIC_WRITE);
    if (lease == null) {
      throw new NoSuchElementException("No lease " + leaseId);
    }
    if (lease.getAnonymizedOn() != null) {
      return false;
    }
    if (lease.isDraft()) {
      throw new IllegalStateException(
          "Lease " + lease.getLeaseNumber() + " is a draft and cannot be anonymized");
    }
    if (lease.getEndDate() == null || lease.getEndDate().isAfter(anonymizedOn)) {
      throw new IllegalStateException(
          "Lease " + lease.getLeaseNumber() + " has not ended and cannot be anonymized");
    }
    // Locking rule of the aggregate (F-85): a change raises the lease version.
    em.lock(lease, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    lease.anonymize(anonymizedOn);
    // The Envers history keeps old offset notes and excess reasons; it is kept only as long as the
    // data itself. Filter on the history's own lease_id, so revisions of deposits removed since are
    // covered too.
    em.createNativeQuery(
            "UPDATE deposit_aud SET offset_note = NULL, excess_reason = NULL WHERE lease_id = :lease")
        .setParameter("lease", leaseId)
        .executeUpdate();
    em.createNativeQuery("UPDATE lease_aud SET remark = NULL WHERE id = :lease")
        .setParameter("lease", leaseId)
        .executeUpdate();
    events.publishEvent(new LeaseAnonymizedEvent(leaseId));
    return true;
  }

  @Override
  public boolean isAnonymized(long leaseId) {
    return !em.createQuery(
            "SELECT l.id FROM Lease l WHERE l.id = :lease AND l.anonymizedOn IS NOT NULL",
            Long.class)
        .setParameter("lease", leaseId)
        .getResultList()
        .isEmpty();
  }
}
