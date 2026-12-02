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
}
