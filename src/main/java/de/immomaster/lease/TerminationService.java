package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementPeriodLockedException;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Termination of a lease (Kündigung, F-13, UC-06) and the derived lease status (spec 2.3.3).
 * Recording a termination is for ADMIN and CLERK only.
 */
public interface TerminationService {

  /**
   * Proposes the end of the lease by § 573c Abs. 1 BGB: received by the 3rd working day of a month,
   * the lease ends at the end of the month after next, otherwise one month later. Working days are
   * Monday to Saturday without the nationwide public holidays
   * (docs/decisions/2026-12-03-lease-termination-working-days.md). A landlord's notice of a
   * residential lease is extended by 3 months after 5 and by 6 months after 8 years since the start
   * of the lease, counted to the day of receipt.
   *
   * @param leaseId the lease
   * @param receivedOn the day the termination was received
   * @param terminatedBy who terminates
   * @return the proposal
   * @throws BusinessException if the lease does not exist
   */
  TerminationProposal proposeEndDate(
      long leaseId, LocalDate receivedOn, TerminatingParty terminatedBy);

  /**
   * Records or corrects the termination of an active lease. The end date may differ from the
   * proposal; an earlier one gives a warning, as does a receipt after today (the status stays
   * active until then). The lease units, parties and condition periods that ran to the former end
   * then end with the lease, so the units are free afterwards (F-03, F-16). A later end is checked
   * against the occupancy (BR-03). No day of a released settlement period may change (BR-08).
   * Publishes {@link LeaseTerminatedEvent} and, if the end changed, {@link LeaseChangedEvent} from
   * the first changed day.
   *
   * @param leaseId the lease, not a draft and not anonymized
   * @param expectedVersion the version the form was loaded with
   * @param data the termination; the end date on or after the start and the receipt
   * @return the lease, its new version and warnings
   * @throws BusinessException if a check fails or nothing changes
   * @throws OccupancyConflictException if a later end overlaps another lease of a unit
   * @throws SettlementPeriodLockedException if a changed day lies in a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult terminate(long leaseId, long expectedVersion, TerminationData data);

  /**
   * Returns the recorded termination of a lease.
   *
   * @param leaseId the lease
   * @return the termination; empty if the lease does not exist or was not terminated
   */
  Optional<TerminationData> terminationOf(long leaseId);

  /**
   * Derives the status of a lease at a reference date (spec 2.3.3).
   *
   * @param leaseId the lease
   * @param referenceDate the day
   * @return the status; empty if the lease does not exist
   */
  Optional<LeaseStatus> statusOf(long leaseId, LocalDate referenceDate);
}
