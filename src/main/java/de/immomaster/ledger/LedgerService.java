package de.immomaster.ledger;

import de.immomaster.common.DateRange;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;

/**
 * Public API of the rent ledger (Mietkonto) for settlement and reporting.
 *
 * <p>All amounts are {@link de.immomaster.common.Money} and exact (2 decimals as booked). Methods
 * are read-only except {@link #bookSettlementResult(SettlementBooking)}.
 */
public interface LedgerService {

  /**
   * Prepayments of a lease in a period, per prepayment type (F-43, R-10, E-02).
   *
   * <p>A charge counts if its due date lies in {@code period}. VZ_SOLL sums those prepayment
   * charges (incl. corrections); VZ_IST sums the payments allocated to them, regardless of when the
   * payment arrived. Types without charges in the period are returned with zero amounts, so the
   * result always has one entry per prepayment type.
   *
   * @param period usually the settlement period; must not be open-ended
   * @return one summary per prepayment type, in the order of {@link ChargeType}
   */
  List<PrepaymentSummary> prepaymentsFor(long leaseId, DateRange period);

  /**
   * Books a released settlement result into the ledger (F-25): an amount due as a receivable, a
   * credit as a credit note (charge type SETTLEMENT_BALANCE). Idempotent per (settlement period,
   * lease, letter version); a higher letter version books only the difference. Publishes {@link
   * LedgerChangedEvent}.
   */
  void bookSettlementResult(SettlementBooking booking);

  /**
   * Balances of all leases of a property at a reference date (F-23, R-14), e.g. for the property
   * account view.
   *
   * @return one entry per lease that has charges or payments up to the reference date, ordered by
   *     lease ID
   */
  List<LeaseBalance> balancesFor(long propertyId, LocalDate referenceDate);

  /**
   * Open charges of one lease at a reference date (R-14, F-61).
   *
   * @return the arrears, {@link Arrears#isEmpty() empty} if everything due is paid
   */
  Arrears arrearsFor(long leaseId, LocalDate referenceDate);

  /**
   * Arrears of all leases of a property at a reference date, in one call (for the arrears list and
   * dashboard alerts, F-61).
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
}
