package de.immomaster.settlement.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Settlement lines per party and cost item. To replace the results of a period, delete its lines
 * first ({@code deleteAll(findByPeriodId(..))}), then its party settlements; entity deletes are
 * audited by Envers (F-81), bulk queries would not be.
 */
public interface SettlementLineRepository extends JpaRepository<SettlementLine, Long> {

  /** The lines of one party settlement, ordered by cost item. */
  List<SettlementLine> findByPartySettlementIdOrderByCostItemIdAsc(long partySettlementId);

  /** All lines of a period, e.g. for control totals (R-13) and the verification report. */
  @Query(
      "select l from SettlementLine l join fetch l.partySettlement ps"
          + " where ps.settlementPeriod.id = :periodId order by ps.leaseId, l.costItemId")
  List<SettlementLine> findByPeriodId(@Param("periodId") long periodId);
}
