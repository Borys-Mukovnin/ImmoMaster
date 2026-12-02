package de.immomaster.ledger.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Booked settlement releases (F-25, F-46). */
public interface SettlementBookingRecordRepository
    extends JpaRepository<SettlementBookingRecord, Long> {

  /** The latest release booked for a lease and settlement period. */
  Optional<SettlementBookingRecord> findFirstByLeaseIdAndSettlementPeriodIdOrderByReleaseNumberDesc(
      long leaseId, long settlementPeriodId);

  /** The first release booked for a lease and settlement period. */
  Optional<SettlementBookingRecord> findFirstByLeaseIdAndSettlementPeriodIdOrderByReleaseNumberAsc(
      long leaseId, long settlementPeriodId);

  /** All releases of a lease, to find the settlement periods covering some months. */
  @Query("SELECT r FROM SettlementBookingRecord r WHERE r.leaseId = :leaseId")
  List<SettlementBookingRecord> findByLease(@Param("leaseId") long leaseId);
}
