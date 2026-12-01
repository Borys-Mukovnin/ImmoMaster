package de.immomaster.reporting;

import java.time.LocalDate;

/** Dashboard key figures (F-60). */
public interface DashboardService {

  /**
   * Computes the key figures at a reference date from the current master and lease data. Draft
   * leases are ignored. Monthly amounts come from the condition period valid on the reference date
   * (T-17: a rent change from 01.11. shows on 31.12.).
   *
   * @param propertyId the property, {@code null} for all properties
   * @param referenceDate the reference date (Stichtag)
   * @return the figures; all zero for a property without units or leases
   */
  DashboardFigures keyFigures(Long propertyId, LocalDate referenceDate);
}
