package de.immomaster.lease;

import java.time.LocalDate;
import java.util.List;

/**
 * Occupancy and status overview of a property at a freely chosen reference date (F-03). The status
 * of each unit is derived (spec 2.3.3); vacancy is never stored (E-10). Implemented by lease
 * because it owns the occupancy (decision 2026-11-30-cross-module-communication).
 */
public interface OccupancyOverviewService {

  /**
   * Returns every rental unit of a property with its status at the reference date and its lease
   * history. Drafts don't count (docs/decisions/2026-12-03-lease-drafts-reserve-occupancy.md).
   *
   * @param propertyId the property
   * @param referenceDate the reference date
   * @return ordered by unit code; empty for an unknown property or one without units
   */
  List<UnitOccupancy> overview(long propertyId, LocalDate referenceDate);
}
