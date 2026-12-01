package de.immomaster.ledger;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;

/**
 * Public API of the rent ledger (Mietkonto) for settlement and reporting.
 *
 * <p>All amounts are {@link Money}, exact to the cent as booked. Methods are read-only except
 * {@link #bookSettlementResult(SettlementBooking)}. How corrections, credit notes and reference
 * dates count is fixed in decision {@code
 * docs/decisions/2026-12-01-ledger-negative-charges-and-reference-date.md}.
 */
public interface LedgerService {

  /**
   * Prepayments of a lease in a period, per prepayment type (F-43, R-10, E-02).
   *
   * <p>A charge counts if its month lies in {@code period} (for monthly charges this equals "due in
   * P"; corrections count in the month they correct). VZ_SOLL is the net sum of those prepayment
   * charges; VZ_IST is what was paid on them, regardless of when the payment arrived, capped at
   * VZ_SOLL per month and type. Types without charges are returned with zero amounts.
   *
   * @param period usually the settlement period
   * @return one summary per prepayment type, in the order of {@link ChargeType}
   * @throws IllegalArgumentException if the period is open-ended
   */
  List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period);

  /**
   * Books a released settlement result into the ledger (F-25): an amount due as a receivable, a
   * credit as a credit note (charge type SETTLEMENT_BALANCE, month of the due date).
   *
   * <p>Idempotent: the ledger books the difference between {@link SettlementBooking#balance()} and
   * what is already booked for this settlement period and lease. The same letter version again is a
   * no-op; a lower one is rejected. A balance of 0 after an earlier booking reverses it, so
   * settlement sends a 0-booking for a lease that is no longer part of a re-released period.
   * Publishes {@link LedgerChangedEvent}; settlement must not treat that event for its own booking
   * as a data change.
   *
   * @throws IllegalStateException if a higher letter version is already booked for this period and
   *     lease
   */
  void bookSettlementResult(SettlementBooking booking);

  /**
   * Balances of all leases of a property at a reference date (F-23, R-14), e.g. for the property
   * account view. Only payments dated on or before the reference date count.
   *
   * @return one entry per lease that has charges or payments up to the reference date, ordered by
   *     lease ID
   */
  List<LeaseBalance> balancesFor(long propertyId, LocalDate referenceDate);

  /**
   * Open charges of one lease at a reference date (R-14, F-61): per month and type, what is due on
   * or before the reference date and not settled by payments dated on or before it (credits are
   * applied like payments). {@link Arrears#total()} equals {@link LeaseBalance#arrears()} for the
   * same lease and date.
   *
   * @return the arrears, {@link Arrears#isEmpty() empty} if everything due is paid
   */
  Arrears arrearsFor(long leaseId, LocalDate referenceDate);

  /**
   * Arrears of all leases of a property at a reference date, in one call (for the arrears list and
   * dashboard alerts, F-61). Same rules as {@link #arrearsFor(long, LocalDate)}.
   *
   * @return only leases with arrears, ordered by lease ID
   */
  List<Arrears> arrearsOfProperty(long propertyId, LocalDate referenceDate);

  /**
   * Income of a property per month of a year (F-62): payments received and rent due vs paid.
   *
   * @return exactly 12 entries, January to December; months without data have zero amounts
   */
  List<MonthlyIncome> incomeByMonth(long propertyId, Year year);

  /**
   * Payments that are not assigned to any lease yet (F-21, "nicht zugeordnet"), summed per month of
   * their payment date. They belong to no property, so reports show them as a separate line (F-62).
   *
   * @return exactly 12 amounts, January to December
   */
  List<Money> unassignedPaymentsByMonth(Year year);
}
