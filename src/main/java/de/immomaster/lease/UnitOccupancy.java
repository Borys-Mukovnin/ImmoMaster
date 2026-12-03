package de.immomaster.lease;

import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One row of the occupancy overview (F-03): a rental unit with its status at the reference date,
 * the leases holding it then and its lease history.
 *
 * @param rentalUnitId the rental unit
 * @param code the unit code
 * @param unitType the unit type
 * @param location the location in the building, may be null
 * @param livingArea the living area in m², null for units without one
 * @param status the status at the reference date
 * @param occupiedShare the sum of the shares held at the reference date (0 if vacant)
 * @param current the leases holding the unit at the reference date
 * @param history all leases that ever held the unit, oldest first (not drafts)
 * @param blockReason the reason of the unit block at the reference date, or null
 */
public record UnitOccupancy(
    long rentalUnitId,
    String code,
    UnitType unitType,
    String location,
    BigDecimal livingArea,
    UnitStatus status,
    BigDecimal occupiedShare,
    List<OccupancyLease> current,
    List<OccupancyLease> history,
    String blockReason) {

  /** Copies the lists. */
  public UnitOccupancy {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(occupiedShare, "occupiedShare");
    current = List.copyOf(current);
    history = List.copyOf(history);
  }

  /**
   * Returns whether the row matches a search text: unit code, or lease number or tenant of any
   * lease in the history (so a vacant unit can be found by its former tenant), ignoring case.
   *
   * @param query the search text; blank matches every row
   * @return true if the row matches
   */
  public boolean matches(String query) {
    if (query == null || query.isBlank()) {
      return true;
    }
    String q = query.strip().toLowerCase(Locale.GERMAN);
    return contains(code, q)
        || history.stream()
            .anyMatch(lease ->
                contains(lease.leaseNumber(), q)
                    || lease.tenants().stream().anyMatch(t -> contains(t, q)));
  }

  private static boolean contains(String text, String q) {
    return text != null && text.toLowerCase(Locale.GERMAN).contains(q);
  }
}
