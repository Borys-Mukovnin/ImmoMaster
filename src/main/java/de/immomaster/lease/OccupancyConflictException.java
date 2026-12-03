package de.immomaster.lease;

import de.immomaster.common.error.BusinessException;
import java.util.List;

/**
 * Saving a lease would occupy a rental unit by more than 1 on some day (F-16, BR-03). The message
 * is the German hint of UC-04 7a, e.g. „Einheit EG_L ist vom 01.08.2025 bis unbefristet durch
 * Vertrag V-2025-014 belegt.“
 */
public class OccupancyConflictException extends BusinessException {

  private static final long serialVersionUID = 1L;

  private final transient List<OccupancyConflict> conflicts;

  /**
   * Creates the exception.
   *
   * @param message German message for the user
   * @param conflicts the conflicting lease units, at least one
   */
  public OccupancyConflictException(String message, List<OccupancyConflict> conflicts) {
    super(message);
    this.conflicts = List.copyOf(conflicts);
  }

  /**
   * Returns the existing lease units that conflict, e.g. to mark the unit in the wizard.
   *
   * @return ordered by rental unit as planned, then start date; empty only if a single save
   *     over-occupies a unit by itself
   */
  public List<OccupancyConflict> conflicts() {
    return conflicts;
  }
}
