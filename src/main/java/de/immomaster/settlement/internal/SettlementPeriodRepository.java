package de.immomaster.settlement.internal;

import de.immomaster.settlement.SettlementStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Settlement periods (F-40). */
public interface SettlementPeriodRepository extends JpaRepository<SettlementPeriod, Long> {

  /** The period of a property and year (unique). */
  Optional<SettlementPeriod> findByPropertyIdAndYear(long propertyId, int year);

  /** The periods of a property in a status, e.g. the CALCULATED ones to reset. */
  List<SettlementPeriod> findByPropertyIdAndStatusOrderByYearAsc(
      long propertyId, SettlementStatus status);

  /** All periods of a property, newest first. */
  List<SettlementPeriod> findByPropertyIdOrderByYearDesc(long propertyId);

  /**
   * Whether a period of the property in one of the given states covers a day, e.g. RELEASED or
   * CLOSED for the settlement lock (F-46, BR-08).
   */
  @Query(
      "select count(p) > 0 from SettlementPeriod p where p.propertyId = :propertyId"
          + " and p.status in :statuses and p.periodStart <= :date and p.periodEnd >= :date")
  boolean existsCovering(
      @Param("propertyId") long propertyId,
      @Param("date") LocalDate date,
      @Param("statuses") Collection<SettlementStatus> statuses);

  /**
   * Whether a period of the property in one of the given states overlaps the days from {@code from}
   * to {@code to} (both inclusive).
   */
  @Query(
      "select count(p) > 0 from SettlementPeriod p where p.propertyId = :propertyId"
          + " and p.status in :statuses and p.periodStart <= :to and p.periodEnd >= :from")
  boolean existsOverlapping(
      @Param("propertyId") long propertyId,
      @Param("from") LocalDate from,
      @Param("to") LocalDate to,
      @Param("statuses") Collection<SettlementStatus> statuses);

  /**
   * Whether a period of the property in one of the given states ends on or after {@code from}, i.e.
   * overlaps an open-ended range starting at {@code from} (used by {@code
   * SettlementLock.isLocked(propertyId, DateRange)} for ranges without end).
   */
  @Query(
      "select count(p) > 0 from SettlementPeriod p where p.propertyId = :propertyId"
          + " and p.status in :statuses and p.periodEnd >= :from")
  boolean existsFrom(
      @Param("propertyId") long propertyId,
      @Param("from") LocalDate from,
      @Param("statuses") Collection<SettlementStatus> statuses);

  /**
   * Periods of a property in a status that end on or after a day, e.g. the CALCULATED periods a
   * lease change from that day affects (2.3.3).
   */
  @Query(
      "select p from SettlementPeriod p where p.propertyId = :propertyId and p.status = :status"
          + " and p.periodEnd >= :from order by p.periodStart")
  List<SettlementPeriod> findByPropertyAndStatusEndingFrom(
      @Param("propertyId") long propertyId,
      @Param("status") SettlementStatus status,
      @Param("from") LocalDate from);

  /**
   * Periods in a status that have a party settlement of the lease and overlap the days from {@code
   * from} to {@code to} (both inclusive), e.g. the CALCULATED periods a ledger change of the lease
   * affects (2.3.3).
   */
  @Query(
      "select p from SettlementPeriod p where p.status = :status"
          + " and p.periodStart <= :to and p.periodEnd >= :from"
          + " and exists (select 1 from PartySettlement ps"
          + " where ps.settlementPeriod = p and ps.leaseId = :leaseId)"
          + " order by p.periodStart")
  List<SettlementPeriod> findWithLeaseOverlapping(
      @Param("leaseId") long leaseId,
      @Param("status") SettlementStatus status,
      @Param("from") LocalDate from,
      @Param("to") LocalDate to);

  /** Periods of all properties in one of the given states, e.g. for deadline monitoring (F-47). */
  List<SettlementPeriod> findByStatusInOrderByPeriodEndAsc(Collection<SettlementStatus> statuses);

  /** Periods of all properties for the given years, e.g. to find years without a period (F-47). */
  List<SettlementPeriod> findByYearIn(Collection<Integer> years);
}
