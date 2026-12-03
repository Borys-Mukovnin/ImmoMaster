package de.immomaster.lease;

import de.immomaster.common.DateRange;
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
