package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementPeriodLockedException;
import java.time.LocalDate;

/**
 * Changes the parties of an active lease without a new lease (F-12): a co-tenant joins or leaves,
 * or a person enters the lease after a tenant's death (§ 563 BGB). For such an entry, first add the
 * new party, then end the old one, because a lease needs a party on every day (BR-02). ADMIN and
 * CLERK only.
 *
 * <p>The household size never changes with the parties (E-18); it belongs to the conditions ({@link
 * ConditionChangeService}). Changes may be retroactive, but not with effect in a released
 * settlement period (BR-08, F-46). Each change publishes {@link LeaseChangedEvent} from the first
 * affected day.
 */
public interface PartyChangeService {

  /**
   * Adds a party from a day on until the end of the lease. If the person already is a party with
   * the other role, the role changes on that day: the old entry ends the day before. So a co-tenant
   * can become the main tenant. If the old entry starts on the same day, its role is corrected
   * instead.
   *
   * @param leaseId the lease, not a draft
   * @param expectedVersion the version the form was loaded with
   * @param party person and role
   * @param validFrom first day as a party, within the lease term
   * @return the lease, its new version and hints
   * @throws BusinessException if a check fails
   * @throws SettlementPeriodLockedException if the change reaches into a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult addParty(
      long leaseId, long expectedVersion, LeasePartyData party, LocalDate validFrom);

  /**
   * Sets the last day of a party. The entry stays in the history. A wrong end can be corrected or
   * removed the same way.
   *
   * @param leaseId the lease, not a draft
   * @param expectedVersion the version the form was loaded with
   * @param personId the person of the party
   * @param validFrom first day of the party, because a person can leave and join again
   * @param validTo last day as a party, within the lease term; {@code null} = until the lease ends
   * @return the lease, its new version and hints
   * @throws BusinessException if a check fails, e.g. because the lease would have no party on some
   *     day (BR-02), or nothing changes
   * @throws SettlementPeriodLockedException if the change reaches into a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult changePartyEnd(
      long leaseId, long expectedVersion, long personId, LocalDate validFrom, LocalDate validTo);

  /**
   * Removes a party that was entered by mistake, e.g. the wrong person or start. Someone who leaves
   * the lease gets an end instead ({@link #changePartyEnd}). The audit log keeps the entry (F-81).
   *
   * @param leaseId the lease, not a draft
   * @param expectedVersion the version the form was loaded with
   * @param personId the person of the party
   * @param validFrom first day of the party
   * @return the lease, its new version and hints
   * @throws BusinessException if a check fails, e.g. because the lease would have no party on some
   *     day (BR-02)
   * @throws SettlementPeriodLockedException if the party was valid in a released period
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult removeParty(
      long leaseId, long expectedVersion, long personId, LocalDate validFrom);
}
