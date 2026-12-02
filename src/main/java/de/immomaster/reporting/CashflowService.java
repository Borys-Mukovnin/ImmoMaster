package de.immomaster.reporting;

import java.time.Year;

/** Cashflow report (F-62). */
public interface CashflowService {

  /**
   * Income and expenses per month of a year, and the year's rent due vs paid.
   *
   * <p>Income is what the ledger received for the leases of the property (payment date); expenses
   * are the property's invoices by invoice date. "All properties" means all active properties (a
   * deactivated property counts only when chosen explicitly), as on the dashboard. Payments that
   * belong to no lease are not income of any property; they are reported per month in {@link
   * CashflowMonth#unassigned()}.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @param year the calendar year
   * @return 12 months, January to December; months without data have zero amounts
   */
  CashflowReport report(Long propertyId, Year year);
}
