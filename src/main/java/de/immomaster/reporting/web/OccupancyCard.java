package de.immomaster.reporting.web;

import de.immomaster.lease.OccupancyLease;
import de.immomaster.lease.UnitOccupancy;
import de.immomaster.lease.UnitStatus;
import de.immomaster.masterdata.UnitType;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The card "Belegung zum Stichtag" of figure 7 (F-60): the apartments of one property with area,
 * tenants, lease and status at the reference date, as in the mockup. The other units (garages,
 * parking spaces, …) are summed up by status in one line, so the card covers every unit.
 *
 * <p>The status comes from the lease module's occupancy overview (F-03); the card only labels it,
 * with the same German words as that overview.
 */
final class OccupancyCard {

  /** Same words as the F-03 overview (lease {@code OccupancyController}); keep them in step. */
  private static final Map<UnitStatus, String> LABELS =
      new EnumMap<>(
          Map.of(
              UnitStatus.RENTED, "vermietet",
              UnitStatus.TERMINATED, "gekündigt",
              UnitStatus.VACANT, "frei",
              UnitStatus.BLOCKED, "gesperrt"));

  private static final Map<UnitStatus, String> CSS =
      new EnumMap<>(
          Map.of(
              UnitStatus.RENTED, "status-rented",
              UnitStatus.TERMINATED, "status-terminated",
              UnitStatus.VACANT, "status-vacant",
              UnitStatus.BLOCKED, "status-blocked"));

  private OccupancyCard() {}

  /**
   * One apartment of the card.
   *
   * @param area e.g. "58 m²", empty without a living area
   * @param party the tenants of the leases holding the unit, empty if none
   * @param leases the lease numbers of those leases, empty if none
   */
  record Row(
      String code,
      String area,
      String party,
      String leases,
      String statusLabel,
      String statusCss) {}

  /**
   * The card content.
   *
   * @param rows the apartments, ordered by unit code
   * @param others the other units summed up by status, e.g. "Weitere 9 Einheiten: 8 vermietet, 1
   *     frei"; null if there are none
   */
  record Card(List<Row> rows, String others) {

    public boolean isEmpty() {
      return rows.isEmpty() && others == null;
    }
  }

  /** The card of the units of one property, as returned by the occupancy overview. */
  static Card of(List<UnitOccupancy> units) {
    List<Row> rows =
        units.stream()
            .filter(u -> u.unitType() == UnitType.APARTMENT)
            .map(OccupancyCard::row)
            .toList();
    List<UnitOccupancy> others =
        units.stream().filter(u -> u.unitType() != UnitType.APARTMENT).toList();
    return new Card(rows, others.isEmpty() ? null : others(others));
  }

  /** The German label of a status, as in the F-03 overview. */
  private static String label(UnitStatus status) {
    return LABELS.get(status);
  }

  private static Row row(UnitOccupancy unit) {
    List<OccupancyLease> current = unit.current();
    return new Row(
        unit.code(),
        unit.livingArea() == null ? "" : DashboardView.area(unit.livingArea()) + " m²",
        current.stream()
            .map(lease -> String.join(", ", lease.tenants()))
            .filter(text -> !text.isEmpty())
            .collect(Collectors.joining(" / ")),
        current.stream().map(OccupancyLease::leaseNumber).collect(Collectors.joining(", ")),
        label(unit.status()),
        CSS.get(unit.status()));
  }

  /** "Weitere 9 Einheiten: 8 vermietet, 1 frei", statuses in the order of {@link UnitStatus}. */
  private static String others(List<UnitOccupancy> others) {
    Map<UnitStatus, Long> counts = new EnumMap<>(UnitStatus.class);
    others.forEach(u -> counts.merge(u.status(), 1L, Long::sum));
    String byStatus =
        counts.entrySet().stream()
            .map(e -> e.getValue() + " " + LABELS.get(e.getKey()))
            .collect(Collectors.joining(", "));
    String units =
        others.size() == 1 ? "Weitere Einheit" : "Weitere " + others.size() + " Einheiten";
    return units + ": " + byStatus;
  }
}
