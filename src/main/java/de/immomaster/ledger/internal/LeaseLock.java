package de.immomaster.ledger.internal;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Serialises ledger writes of one lease (charge generation, allocation) until the transaction ends,
 * with a PostgreSQL advisory lock. Re-entrant within one transaction.
 */
@Component
class LeaseLock {

  /** First key of the advisory lock: "ledger per lease" (second key: the lease ID). */
  private static final int NAMESPACE = 20_001;

  private final EntityManager em;

  LeaseLock(EntityManager em) {
    this.em = em;
  }

  /** Waits for and takes the lock of the lease; released at commit or rollback. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lock(long leaseId) {
    em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:namespace, :lease)")
        .setParameter("namespace", NAMESPACE)
        .setParameter("lease", Math.toIntExact(leaseId))
        .getSingleResult();
  }
}
