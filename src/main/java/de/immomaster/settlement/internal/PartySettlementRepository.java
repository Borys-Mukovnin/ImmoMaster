package de.immomaster.settlement.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Individual settlements per party. Results of a period are replaced through {@code
 * deleteAll(findBySettlementPeriodIdOrderByLeaseIdAsc(..))} (after deleting their lines), not a
 * bulk query, so Envers records the deletions (F-81).
 */
public interface PartySettlementRepository extends JpaRepository<PartySettlement, Long> {

  /** The party settlements of a period, ordered by lease. */
  List<PartySettlement> findBySettlementPeriodIdOrderByLeaseIdAsc(long settlementPeriodId);

  /** The settlement of one party in a period (unique). */
  Optional<PartySettlement> findBySettlementPeriodIdAndLeaseId(
      long settlementPeriodId, long leaseId);

  /**
   * The released (or closed) settlements of a lease, newest first, e.g. for retention (F-82, #40).
   * A reopened period is OPEN again and therefore not included.
   */
  @Query(
      "select ps from PartySettlement ps join fetch ps.settlementPeriod p where ps.leaseId = :leaseId"
          + " and p.status in (de.immomaster.settlement.SettlementStatus.RELEASED,"
          + " de.immomaster.settlement.SettlementStatus.CLOSED) order by p.periodEnd desc")
  List<PartySettlement> findReleasedByLeaseIdNewestFirst(@Param("leaseId") long leaseId);

  /**
   * Every lease that ever had a settlement in the period, including results discarded by a reset or
   * reopen, from the Envers history (F-81). On a re-release, the leases among them that are no
   * longer settled get their earlier ledger booking reversed (F-25); the ledger ignores leases it
   * never booked. Delete revisions keep only the ID, so insert and update revisions are read.
   */
  @Query(
      nativeQuery = true,
      value =
          "SELECT DISTINCT lease_id FROM party_settlement_aud"
              + " WHERE settlement_period_id = :settlementPeriodId AND lease_id IS NOT NULL")
  List<Long> findLeaseIdsEverSettled(@Param("settlementPeriodId") long settlementPeriodId);
}
