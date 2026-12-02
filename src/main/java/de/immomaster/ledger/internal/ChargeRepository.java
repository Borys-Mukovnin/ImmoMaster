package de.immomaster.ledger.internal;

import de.immomaster.ledger.ChargeOrigin;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Charges (F-20). */
public interface ChargeRepository extends JpaRepository<Charge, Long> {

  /** First days of the months that already have charges of this origin for the lease. */
  @Query("SELECT DISTINCT c.month FROM Charge c WHERE c.leaseId = :leaseId AND c.origin = :origin")
  List<LocalDate> monthsWithCharges(
      @Param("leaseId") long leaseId, @Param("origin") ChargeOrigin origin);

  /** All charges of a lease, ordered by month, then due date and type. */
  @Query(
      "SELECT c FROM Charge c WHERE c.leaseId = :leaseId"
          + " ORDER BY c.month, c.dueDate, c.chargeType, c.id")
  List<Charge> findByLease(@Param("leaseId") long leaseId);
}
