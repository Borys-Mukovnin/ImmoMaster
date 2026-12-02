package de.immomaster.ledger.internal;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Payments (F-21). */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

  /** Payments without a lease, for the clarification list (UC-07 2a), oldest first. */
  @Query("SELECT p FROM Payment p WHERE p.leaseId IS NULL ORDER BY p.paymentDate, p.id")
  List<Payment> findOpen();

  /** Payments assigned to a lease, oldest first (allocation order, F-22). */
  @Query("SELECT p FROM Payment p WHERE p.leaseId = :leaseId ORDER BY p.paymentDate, p.id")
  List<Payment> findByLease(@Param("leaseId") long leaseId);
}
