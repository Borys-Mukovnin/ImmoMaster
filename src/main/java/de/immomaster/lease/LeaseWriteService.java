package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementPeriodLockedException;

/**
 * Creates leases (F-10, UC-04), for the lease wizard. Only ADMIN and CLERK may call it. Every
 * method runs in its own transaction and rejects with a German {@link BusinessException}.
 *
 * <p>Always checked, also for drafts: start ≤ end, notice period ≥ 0, shares 0 &lt; a ≤ 1, each
 * rental unit once, units and persons exist, amounts ≥ 0 in whole cents, household size ≥ 0 (BR-02,
 * BR-09) and the occupancy (F-16, BR-03; drafts reserve their units). Checked when a lease becomes
 * active: at least one party and one lease unit, all units of one property (BR-02), conditions with
 * a base rent (F-10) and no day of the term in a released settlement period (BR-08). The first
 * condition period starts with the lease (BR-04).
 *
 * <p>The lease number {@code V-<year of start>-<NNN>} is assigned on the first save and never
 * changes (docs/decisions/2026-12-03-lease-number-format.md).
 */
public interface LeaseWriteService {

  /**
   * Creates an active lease with all checks and publishes {@link LeaseChangedEvent} from the start
   * date, so the ledger creates the charges (F-20).
   *
   * @param data the lease
   * @return the lease and warnings (household size 0 for a residential lease)
   * @throws BusinessException if a check fails
   * @throws OccupancyConflictException if a unit is occupied (UC-04 7a)
   * @throws SettlementPeriodLockedException if the term reaches into a released period (7c)
   */
  LeaseSaveResult create(LeaseData data);

  /**
   * Saves a draft („Entwurf speichern“): creates it, or replaces all fields of a stored draft. Only
   * the checks needed to store it consistently run; drafts create no charges and no event.
   *
   * @param leaseId the stored draft, or {@code null} for a new one
   * @param expectedVersion the version the form was loaded with; ignored for a new draft
   * @param data the fields entered so far
   * @return the draft and warnings
   * @throws BusinessException if a check fails or the lease is no longer a draft
   * @throws org.springframework.dao.OptimisticLockingFailureException if the draft was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult saveDraft(Long leaseId, Long expectedVersion, LeaseData data);

  /**
   * Activates a stored draft: runs all checks of {@link #create} on it and publishes {@link
   * LeaseChangedEvent}.
   *
   * @param leaseId the draft
   * @param expectedVersion the version the form was loaded with
   * @return the active lease and warnings
   * @throws BusinessException if a check fails or the lease is not a draft
   * @throws org.springframework.dao.OptimisticLockingFailureException if the draft was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult activate(long leaseId, long expectedVersion);
}
