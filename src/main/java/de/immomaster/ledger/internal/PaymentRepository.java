package de.immomaster.ledger.internal;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Payments (F-21). */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

  /** Payments without a lease, for the clarification list (UC-07 2a), oldest first. */
  @Query("SELECT p FROM Payment p WHERE p.leaseId IS NULL ORDER BY p.paymentDate, p.id")
  List<Payment> findOpen();

  /** Payments without a lease dated within a period (both inclusive), oldest first (F-62). */
  @Query(
      "SELECT p FROM Payment p WHERE p.leaseId IS NULL AND p.paymentDate BETWEEN :from AND :to"
          + " ORDER BY p.paymentDate, p.id")
  List<Payment> findOpenBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);

  /** Payments assigned to a lease, oldest first (allocation order, F-22). */
  @Query("SELECT p FROM Payment p WHERE p.leaseId = :leaseId ORDER BY p.paymentDate, p.id")
  List<Payment> findByLease(@Param("leaseId") long leaseId);

  /** Leases with payments that still have an IBAN or a remittance text (F-82). */
  @Query(
      "SELECT DISTINCT p.leaseId FROM Payment p WHERE p.leaseId IS NOT NULL"
          + " AND (p.payerIban IS NOT NULL OR p.remittanceInfo IS NOT NULL)")
  List<Long> leasesWithPersonalData();

  /**
   * Removes the personal data in all revisions of the payments of a lease, like {@link
   * Payment#anonymize}, also in those from before the payment was assigned to the lease. Envers has
   * no API for this.
   */
  @Modifying
  @Query(
      value =
          """
          UPDATE payment_aud SET payer_iban = NULL, remittance_info = NULL
          WHERE lease_id = :leaseId
             OR id IN (SELECT p.id FROM payment p WHERE p.lease_id = :leaseId)
          """,
      nativeQuery = true)
  void anonymizeHistory(@Param("leaseId") long leaseId);
}
