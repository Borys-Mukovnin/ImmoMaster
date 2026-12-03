package de.immomaster.lease.internal;

import de.immomaster.common.DateRange;
import de.immomaster.lease.EndedLeaseParties;
import de.immomaster.lease.LeaseAnonymizationService;
import de.immomaster.lease.LeaseService;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@link LeaseAnonymizationService} on the lease aggregate. */
@Service
@Transactional(readOnly = true)
class LeaseAnonymizationServiceImpl implements LeaseAnonymizationService {

  private final EntityManager em;
  private final LeaseService leases;

  LeaseAnonymizationServiceImpl(EntityManager em, LeaseService leases) {
    this.em = em;
    this.leases = leases;
  }

  @Override
  public List<EndedLeaseParties> endedLeases(LocalDate endedOnOrBefore) {
    Objects.requireNonNull(endedOnOrBefore, "endedOnOrBefore");
    List<Lease> ended =
        em.createQuery(
                "SELECT DISTINCT l FROM Lease l LEFT JOIN FETCH l.parties"
                    + " WHERE l.draft = false AND l.anonymizedOn IS NULL"
                    + " AND l.endDate IS NOT NULL AND l.endDate <= :date",
                Lease.class)
            .setParameter("date", endedOnOrBefore)
            .getResultList();
    // A monthly run over few hundred leases: one summary lookup per ended lease is fine.
    return ended.stream()
        .sorted(Comparator.comparing(Lease::getEndDate).thenComparing(Lease::getId))
        .map(l ->
            new EndedLeaseParties(
                leases.findById(l.getId()).orElseThrow(),
                l.getParties().stream().map(LeaseParty::getPersonId).distinct().sorted().toList()))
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
    Lease lease = em.find(Lease.class, leaseId);
    if (lease == null) {
      throw new NoSuchElementException("No lease " + leaseId);
    }
    if (lease.getAnonymizedOn() != null) {
      return false;
    }
    if (lease.isDraft() || lease.getEndDate() == null || lease.getEndDate().isAfter(anonymizedOn)) {
      throw new IllegalStateException(
          "Lease " + lease.getLeaseNumber() + " has not ended and cannot be anonymized");
    }
    lease.anonymize(anonymizedOn);
    // The Envers history keeps old offset notes; it is kept only as long as the data itself.
    em.createNativeQuery(
            "UPDATE deposit_aud SET offset_note = NULL"
                + " WHERE id IN (SELECT id FROM deposit WHERE lease_id = :lease)")
        .setParameter("lease", leaseId)
        .executeUpdate();
    return true;
  }
}
