package de.immomaster.settlement.internal;

import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps an input change from getting lost while a calculation runs (spec 2.3.3). A run reads its
 * input while the period is still OPEN and sets CALCULATED only at its commit. The reset after an
 * input change looks for CALCULATED periods, so without this lock it would see OPEN, reset nothing,
 * and the run would then commit results from the old data.
 *
 * <p>Runs hold the lock shared, so they don't wait for each other. A reset takes it exclusively and
 * so waits until every running calculation has committed, then sees its CALCULATED status. A run
 * that starts after the change was committed reads the new data, and is still reset if it ends
 * before the reset runs: one recalculation too many, never old results. The input events don't all
 * carry a property (a ledger change names only the lease), so there is one lock for all periods;
 * resets are short.
 *
 * <p>PostgreSQL advisory locks, released at commit or rollback.
 */
@Component
class CalculationLock {

  /** First key of the advisory lock: "settlement calculation" (F-42); the second key is 0. */
  static final int NAMESPACE = 42_001;

  private final EntityManager em;

  CalculationLock(EntityManager em) {
    this.em = em;
  }

  /** Taken by a calculation run before it reads anything; other runs may hold it at once. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void forCalculation() {
    take("pg_advisory_xact_lock_shared");
  }

  /** Taken before a reset after an input change; waits for the running calculations. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void forInputChange() {
    take("pg_advisory_xact_lock");
  }

  private void take(String function) {
    em.createNativeQuery("SELECT 1 FROM " + function + "(:namespace, 0)")
        .setParameter("namespace", NAMESPACE)
        .getSingleResult();
  }
}
