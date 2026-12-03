package de.immomaster.lease;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import java.util.Optional;

/** The deposit of a lease (Kaution, F-14) with the limit of BR-05 / E-22. */
public interface DepositService {

  /**
   * Returns the deposit of a lease.
   *
   * @param leaseId the lease
   * @return the deposit, empty if none is recorded or the lease is unknown
   */
  Optional<DepositDetails> deposit(long leaseId);

  /**
   * Returns the highest deposit of a lease that needs no reason (BR-05, E-22): system parameter
   * {@code lease.deposit-max-net-base-rents} (3) times the base rent in force at the start of the
   * lease (§ 551 Abs. 1 BGB: the rent at the time the lease is concluded).
   *
   * @param leaseId the lease
   * @return the limit; empty for a garage/parking lease, an unknown lease or one without base rent
   */
  Optional<Money> depositLimit(long leaseId);

  /**
   * Whether a deposit can be recorded or changed: the lease exists and is neither a draft nor
   * anonymized (F-82).
   *
   * @param leaseId the lease
   * @return true if {@link #saveDeposit} may be called for it
   */
  boolean depositEditable(long leaseId);

  /**
   * Records or changes the deposit of a lease (F-14): type, amount, payments (also instalments),
   * refund and offset note. The list of payments replaces the stored one. A residential lease's
   * deposit above {@link #depositLimit} is saved only with a reason and then returns a warning
   * (BR-05, T-22); at or below the limit a reason is dropped. Not for drafts or anonymized leases.
   *
   * @param leaseId the lease
   * @param expectedVersion the version the form was loaded with
   * @param data the complete deposit
   * @return the lease, its new version and warnings
   * @throws DepositAboveLimitException if the amount exceeds the limit and no reason is given
   * @throws BusinessException if another check fails
   * @throws org.springframework.dao.OptimisticLockingFailureException if the lease was changed in
   *     the meantime (F-85)
   */
  LeaseSaveResult saveDeposit(long leaseId, long expectedVersion, DepositData data);
}
