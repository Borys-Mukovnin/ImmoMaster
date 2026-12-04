package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * Read API of the lease module for other modules (ledger F-20/F-21, costs, settlement, reporting).
 * All methods are read-only; nothing here changes a lease.
 */
public interface LeaseService {

  /**
   * Finds a lease, drafts included.
   *
   * @param leaseId the lease ID
   * @return the lease, empty if it does not exist
   */
  Optional<LeaseSummary> findById(long leaseId);

  /**
   * Finds a lease by its number, e.g. from the remittance information of a payment (F-21).
   * Surrounding spaces and case are ignored (lease numbers are generated, so they never differ only
   * by case). Drafts are included; check {@link LeaseSummary#draft()}.
   *
   * @param leaseNumber the lease number, e.g. {@code V-2025-014}
   * @return the lease, empty if no lease has this number
   */
  Optional<LeaseSummary> findByLeaseNumber(String leaseNumber);

  /**
   * Leases that run at least one day in the period (not drafts), e.g. for the monthly charges of
   * all properties (F-20).
   *
   * @param period the period; may be open-ended
   * @return ordered by lease ID
   */
  List<LeaseSummary> activeLeasesIn(DateRange period);

  /**
   * Leases of a property that run at least one day in the period and hold a unit of the property
   * then (not drafts).
   *
   * @param propertyId the property
   * @param period the period; may be open-ended
   * @return ordered by lease ID
   */
  List<LeaseSummary> leasesOfProperty(long propertyId, DateRange period);

  /**
   * The leases of a property in a period with their lease units, condition periods and parties,
   * e.g. the input of a settlement period (F-41, F-42, R-02, R-03) and its letter recipients
   * (F-45). Same leases as {@link #leasesOfProperty} (not drafts). Only lease units of the property
   * and condition periods that intersect the period are included, each limited to the lease term
   * but not cut to the period. All parties are included with their validity; names and addresses
   * come from masterdata by person ID.
   *
   * @param propertyId the property
   * @param period the period; may be open-ended
   * @return ordered by lease ID; empty for an unknown property
   */
  List<LeaseDetails> leaseDetailsOfProperty(long propertyId, DateRange period);

  /**
   * The lease units of a property in force on at least one day of the period, one row each, e.g.
   * for entering consumption values per lease unit and settlement year (F-36). Same lease units as
   * in {@link #leaseDetailsOfProperty} (not drafts, limited to the lease term, not cut to the
   * period; use {@link LeaseUnitDetails#activeIn} for the days within the period).
   *
   * @param propertyId the property
   * @param period the period; may be open-ended
   * @return ordered by rental unit ID, then start, then lease unit ID; empty for an unknown
   *     property
   */
  List<LeaseUnitDetails> leaseUnitsOfProperty(long propertyId, DateRange period);

  /**
   * Finds a lease unit, e.g. to check that a consumption value is saved for a lease unit of the
   * right property and rental unit (F-36).
   *
   * @param leaseUnitId the lease unit
   * @return the lease unit with its validity limited to the lease term; empty if it does not exist,
   *     belongs to a draft, or is never in force within its lease's term
   */
  Optional<LeaseUnitDetails> findLeaseUnit(long leaseUnitId);

  /**
   * The rental units a lease holds on a date, e.g. for the header of the account page (F-23, figure
   * 8). Validities are limited to the lease term. If no lease unit is in force on the date, the
   * units of the last day before it on which one is (a gap or an ended lease), or else those of the
   * first such day (a lease not yet started). Code and area come from masterdata by rental unit ID.
   *
   * @param leaseId the lease
   * @param date the reference date, e.g. today
   * @return rental unit IDs in ascending order, each once; empty for a draft or an unknown lease
   */
  List<Long> rentalUnitIdsOf(long leaseId, LocalDate date);

  /**
   * Rent components of a lease for one month, split where a condition period changes within the
   * month (F-11, BR-04), so the ledger can prorate per R-10. Only days inside the lease term count.
   *
   * @param leaseId the lease
   * @param month the month
   * @return ordered by start day, then component type; empty for a draft, an unknown lease or a
   *     month outside the lease term
   */
  List<MonthlyRentComponent> rentComponentsFor(long leaseId, YearMonth month);

  /**
   * The condition periods of a lease with their amounts and derived values (F-11): total
   * prepayment, gross rent (Warmmiete, T-18) and base rent per m² of living area of the lease's
   * rental units in the period.
   *
   * @param leaseId the lease
   * @return ordered by valid from; empty for an unknown lease
   */
  List<ConditionPeriodDetails> conditionHistory(long leaseId);

  /**
   * All parties of a lease, past and current (F-12), e.g. for matching the payer's IBAN (F-21).
   *
   * @param leaseId the lease
   * @return ordered by valid from, then person ID; empty for an unknown lease
   */
  List<LeasePartySummary> partiesOf(long leaseId);

  /**
   * Leases in which a person is or was a party (not drafts), e.g. to suggest the lease of a payment
   * from the payer (F-21). Ended leases are included: a former tenant may still pay arrears.
   *
   * @param personId the person
   * @return newest start date first
   */
  List<LeaseSummary> leasesOfPerson(long personId);
}
