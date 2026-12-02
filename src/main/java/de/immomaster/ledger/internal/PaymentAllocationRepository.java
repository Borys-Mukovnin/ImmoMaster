package de.immomaster.ledger.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Payment allocations (F-22). */
public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {

  /** All allocations of the payments of a lease. */
  @Query(
      "SELECT a FROM PaymentAllocation a WHERE a.paymentId IN"
          + " (SELECT p.id FROM Payment p WHERE p.leaseId = :leaseId) ORDER BY a.id")
  List<PaymentAllocation> findByLease(@Param("leaseId") long leaseId);
}
