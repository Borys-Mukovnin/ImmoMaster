package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementPeriodLockedException;

/** Changes the conditions of an active lease from a day on (F-11, UC-05). ADMIN and CLERK only. */
public interface ConditionChangeService {

  /**
   * Stores new conditions from {@code validFrom} on. The condition period in force on that day ends
   * the day before and otherwise stays as it was; the new period runs until that period's former
   * end, so later periods are kept and the periods stay gapless and without overlap (BR-04). If a
   * period already starts on that day, its values are corrected instead. Changes may be
   * retroactive, but not with effect in a released settlement period (BR-08). Publishes {@link
   * LeaseChangedEvent} from {@code validFrom}, so the ledger books corrections.
   *
   * @param leaseId the lease, not a draft
   * @param expectedVersion the version the form was loaded with
   * @param data the complete new conditions
   * @return the lease, its new version and warnings (household size 0 for a residential lease)
   * @throws BusinessException if a check fails or nothing changes
   * @throws SettlementPeriodLockedException if the new period reaches into a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85, T-25)
   */
  LeaseSaveResult changeConditions(long leaseId, long expectedVersion, ConditionChangeData data);
}
