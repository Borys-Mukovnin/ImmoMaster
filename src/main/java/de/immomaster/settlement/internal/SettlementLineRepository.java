package de.immomaster.settlement.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Settlement lines per party and cost item. */
public interface SettlementLineRepository extends JpaRepository<SettlementLine, Long> {

  /** The lines of one party settlement, ordered by cost item. */
  List<SettlementLine> findByPartySettlementIdOrderByCostItemIdAsc(long partySettlementId);

  /** All lines of a period, e.g. for control totals (R-13) and the verification report. */
  @Query(
      "select l from SettlementLine l join fetch l.partySettlement ps"
          + " where ps.settlementPeriod.id = :periodId order by ps.leaseId, l.costItemId")
  List<SettlementLine> findByPeriodId(@Param("periodId") long periodId);

  /** Deletes the lines of a period before a new calculation run (only while not released). */
  @Modifying
  @Query(
      "delete from SettlementLine l where l.partySettlement.id in"
          + " (select ps.id from PartySettlement ps where ps.settlementPeriod.id = :periodId)")
  int deleteByPeriodId(@Param("periodId") long periodId);
}
