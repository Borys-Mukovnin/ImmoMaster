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
 * {@link #bookSettlementResult(SettlementBooking)} and {@link #reverseSettlementResult}. How
 * corrections, credit notes and reference dates count is fixed in decision {@code
 * docs/decisions/2026-12-01-ledger-negative-charges-and-reference-date.md}.
 */
public interface LedgerService {

  /**
   * Prepayments of a lease in a period, per prepayment type (F-43, R-10, E-02).
   *
   * <p>A charge counts if its month overlaps {@code period} (inclusive), e.g. August for a period
   * from 15.08. to 31.12. For monthly charges this equals "due in P"; corrections count in the
   * month they correct. Per month and type:
   *
   * <ul>
   *   <li>VZ_SOLL is the net sum of the prepayment charges, but at least 0. A net-negative month is
   *       a credit in the ledger (decision rule 2), not a negative prepayment.
   *   <li>VZ_IST is what settled those charges, capped at the month's VZ_SOLL. It counts payments
   *       and credits applied to them (e.g. last year's credit note).
   *   <li>Both ignore the bookings of this period's own settlement (its credit note and the closing
   *       of open prepayments, see {@link #bookSettlementResult}), and once the period was released
   *       for the lease, both are computed as at the day of its first release (decision rules 3 and
   *       4: charges due and payments dated on or before that day). So the result does not depend
   *       on an earlier release, and a payment made after the release never counts for the period.
   * </ul>
   *
   * Types without charges are returned with zero amounts.
   *
   * @param period usually the settlement period
   * @return one summary per prepayment type, in the order of {@link ChargeType}
   * @throws IllegalArgumentException if the period is open-ended
   */
  List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period);

  /**
   * Books a released settlement result into the ledger (F-25): an amount due as a receivable, a
   * credit as a credit note (charge type SETTLEMENT_BALANCE, month of the due date; later releases
   * book their difference in that same month).
   *
   * <p><b>Open prepayments are closed (E-02, E-03).</b> The open part of the lease's prepayment
   * charges in the months that overlap {@link SettlementBooking#period()} is closed: the claim to
   * prepayments ends once the settlement is due, and the settlement balance already contains what
   * was not paid. They are neither arrears nor credit afterwards. Example (T-14 extended): cost
   * share 1,000, VZ_SOLL 1,200, VZ_IST 900: receivable 100, and the 300 open prepayments are
   * closed, so the tenant owes 100 in total, not 400.
   *
   * <p><b>Idempotent per release.</b> The key is (settlement period, lease, release number). The
   * ledger books the difference between {@link SettlementBooking#balance()} and what is already
   * booked for this period and lease, and recomputes the closing the same way. The same release
   * number with the same balance again is a no-op. A balance of 0 means "settled with result 0":
   * the earlier balance is taken back, the closing stays. For a lease that is no longer part of a
   * re-released period, use {@link #reverseSettlementResult}. Publishes {@link LedgerChangedEvent};
   * settlement must not treat that event for its own booking as a data change.
   *
   * @throws IllegalStateException if this period and lease already have a higher release number
   *     booked, or the same release number with a different balance or period, or as a reversal
   */
  void bookSettlementResult(SettlementBooking booking);

  /**
   * Takes back an earlier settlement booking of a lease that is no longer part of a re-released
   * period (F-25, F-46): the balance and the closing of open prepayments are reversed with lines of
   * this release, so the prepayments are open again. Nothing happens if the period was never booked
   * for the lease; the same release again is a no-op.
   *
   * @param releaseNumber the new release of the period, higher than the booked one
   * @throws IllegalStateException if a higher release is already booked, or this release was booked
   *     as a result
   */
  void reverseSettlementResult(long leaseId, long settlementPeriodId, int releaseNumber);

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
