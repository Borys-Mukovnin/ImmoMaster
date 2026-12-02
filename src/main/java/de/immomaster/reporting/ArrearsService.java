package de.immomaster.reporting;

import java.time.LocalDate;
import java.util.List;

/** Arrears per lease with the alert levels of E-23 (F-61). */
public interface ArrearsService {

  /**
   * Leases with overdue rent or other charges at a reference date, each with its level (E-23).
   *
   * <p>A charge is overdue from the day after its due date. A lease is listed once the oldest
   * overdue charge is more than {@code reporting.arrears-notice-days} past its due date. Details:
   * decision {@code docs/decisions/2026-12-02-reporting-arrears-levels.md}.
   *
   * @param propertyId the property, {@code null} for all active properties
   * @param referenceDate the reference date (Stichtag)
   * @return the entries, ordered by level (kritisch first), then amount (highest first), then lease
   *     number
   * @throws UnsupportedOperationException while the ledger cannot provide arrears yet (until #15)
   */
  List<ArrearsEntry> arrears(Long propertyId, LocalDate referenceDate);
}
