package de.immomaster.lease.internal;

import de.immomaster.common.error.BusinessException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.OptimisticLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Loads a lease to change it after it became active (F-11, F-12). */
@Component
class ActiveLeases {

  private final LeaseRepository leases;
  private final EntityManager em;

  ActiveLeases(LeaseRepository leases, EntityManager em) {
    this.leases = leases;
    this.em = em;
  }

  /**
   * Loads the lease and raises its version, which locks the whole aggregate (F-85, see {@link
   * Lease}). So the version returned to the form is the committed one, and a concurrent change is
   * rejected here.
   *
   * @throws BusinessException if the lease doesn't exist, is a draft or is anonymized
   * @throws ObjectOptimisticLockingFailureException if it doesn't have the expected version
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public Lease loadForChange(long leaseId, long expectedVersion) {
    Lease lease =
        leases
            .findById(leaseId)
            .orElseThrow(() -> new BusinessException("Der Mietvertrag existiert nicht."));
    if (lease.getVersion() != expectedVersion) {
      throw new ObjectOptimisticLockingFailureException(Lease.class, leaseId);
    }
    try {
      em.lock(lease, LockModeType.PESSIMISTIC_FORCE_INCREMENT);
    } catch (OptimisticLockException e) {
      // Spring only translates this in repositories; the pages expect Spring's exception
      throw new ObjectOptimisticLockingFailureException(Lease.class, leaseId, e);
    }
    if (lease.isDraft()) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist ein Entwurf. Er wird im Assistenten geändert.");
    }
    if (lease.getAnonymizedOn() != null) {
      throw new BusinessException(
          "Vertrag "
              + lease.getLeaseNumber()
              + " ist anonymisiert und kann nicht geändert werden.");
    }
    return lease;
  }
}
