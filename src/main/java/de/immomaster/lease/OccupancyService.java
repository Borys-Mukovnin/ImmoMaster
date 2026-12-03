package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.util.Collection;
import java.util.List;

/**
 * Occupancy of rental units by lease units (F-16, BR-03, E-10). Read-only: the check is called by
 * the lease services before they save, the usage segments serve the occupancy overview (F-03) and
 * the settlement engine.
 */
public interface OccupancyService {

  /**
   * Checks that per rental unit and day the shares of all lease units, including the planned ones,
   * add up to at most 1 (F-16, BR-03). The check is day-exact; open-ended periods run forever, and
   * a period ending on 31.05. does not overlap one starting on 01.06. Drafts count: they reserve
   * their units (docs/decisions/2026-12-03-lease-drafts-reserve-occupancy.md).
   *
   * <p>The database rejects overlapping full shares as a safety net only; this check gives the
   * user-facing message and also covers partial shares. Like that constraint, it counts the stored
   * validity of each lease unit, so ending a lease (F-13) must end its lease units too.
   *
   * <p>Call it inside the saving transaction, before the planned lease units are flushed: it takes
   * a lock per rental unit until that transaction ends, so concurrent saves of partial shares are
   * checked one after the other.
   *
   * @param leaseId the lease being changed, whose stored lease units the planned ones replace and
   *     are therefore ignored; {@code null} for a new lease
   * @param planned the lease units the lease will hold after saving
   * @throws OccupancyConflictException if a unit would be occupied by more than 1 on any day
   * @throws org.springframework.transaction.IllegalTransactionStateException without a transaction
   */
  void checkOccupancy(Long leaseId, Collection<PlannedOccupancy> planned);

  /**
   * Splits the period into usage segments per rental unit (E-10): a new segment starts whenever a
   * lease unit starts or ends. Gaps are returned as vacant segments, so the segments of a unit
   * cover the whole period. Drafts are not counted: they are not in use and create no charges. A
   * lease unit counts only within its lease's term.
   *
   * @param rentalUnitIds the rental units
   * @param period the period; may be open-ended
   * @return ordered by rental unit ID, then start date; unknown units get one vacant segment
   */
  List<UsageSegment> usageSegments(Collection<Long> rentalUnitIds, DateRange period);
}
