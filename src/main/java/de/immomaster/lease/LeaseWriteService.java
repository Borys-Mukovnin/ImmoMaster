package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementPeriodLockedException;
import java.util.List;
import java.util.Optional;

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

  /**
   * Creates an existing lease from the CSV import (F-83) with the lease number and the condition
   * periods from the files. Runs the same checks as {@link #create} (BR-02, BR-03, BR-08, BR-09);
   * in addition the number must not exist yet and the condition periods must start with the lease
   * and lie within its term (BR-04). They are stored gaplessly: each runs until the day before the
   * next one. Publishes {@link LeaseChangedEvent} from the start date like {@link #create}.
   *
   * <p>Joins the caller's transaction, so the import can store all leases or none. A thrown
   * exception marks that transaction rollback-only: a dry run must roll back, not commit. Later
   * generated numbers {@code V-<year>-<NNN>} continue after imported numbers of the same format.
   *
   * @param data the lease from the files
   * @return the lease and warnings (household size 0 for a residential lease)
   * @throws LeaseImportException naming the field (and the condition period) of the first rule the
   *     lease breaks; its cause is the original exception, e.g. an {@link
   *     OccupancyConflictException}
   */
  LeaseSaveResult importLease(LeaseImportData data);

  /**
   * Runs the checks of a save without saving anything, e.g. when the wizard moves to the next step
   * (UC-04, UC-17). With {@code complete} these are the checks of {@link #create}, otherwise those
   * of {@link #saveDraft}.
   *
   * @param leaseId the stored draft the data would replace, or {@code null} for a new lease; its
   *     own lease units then don't count as a conflict
   * @param data the fields entered so far
   * @param complete whether all checks of an active lease run
   * @return the warnings the save would give
   * @throws BusinessException if a check fails
   * @throws OccupancyConflictException if a unit is occupied (UC-04 7a)
   * @throws SettlementPeriodLockedException with {@code complete}, if the term reaches into a
   *     released period (7c)
   */
  List<String> check(Long leaseId, LeaseData data, boolean complete);

  /**
   * Loads a stored draft for editing, e.g. to continue it in the wizard.
   *
   * @param leaseId the lease
   * @return the draft with its version and fields; empty if there is no such lease or it is no
   *     longer a draft
   */
  Optional<LeaseDraft> findDraft(long leaseId);
}
