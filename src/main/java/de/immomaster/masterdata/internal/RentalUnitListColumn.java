package de.immomaster.masterdata.internal;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/** Sortable columns of the list of rental units (3.5). */
public enum RentalUnitListColumn {
  PROPERTY("Liegenschaft"),
  CODE("Kürzel"),
  TYPE("Typ"),
  LOCATION("Lage"),
  AREA("Wohnfläche"),
  RENTABLE_FROM("Vermietbar ab"),
  RENTABLE_UNTIL("Vermietbar bis");

  private final String label;

  RentalUnitListColumn(String label) {
    this.label = label;
  }

  /** The column for a request parameter; PROPERTY for a missing or unknown value. */
  public static RentalUnitListColumn parse(String param) {
    return Arrays.stream(values())
        .filter(c -> c.param().equals(param))
        .findFirst()
        .orElse(PROPERTY);
  }

  public String param() {
    return name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  public String label() {
    return label;
  }

  /**
   * Rows with the same value are sorted by property, code, then ID, so the pages never overlap.
   * Types keep the order of F-02: apartment, garage, parking space, storage, other.
   */
  Comparator<RentalUnitListRow> order(boolean ascending) {
    Comparator<RentalUnitListRow> primary =
        switch (this) {
          case PROPERTY -> ListSorting.byText(RentalUnitListRow::propertyName, ascending);
          case CODE -> ListSorting.byText(RentalUnitListRow::code, ascending);
          case TYPE -> ListSorting.byValue(RentalUnitListRow::unitType, ascending);
          case LOCATION -> ListSorting.byText(RentalUnitListRow::location, ascending);
          case AREA -> ListSorting.byValue(RentalUnitListRow::livingArea, ascending);
          case RENTABLE_FROM -> ListSorting.byValue(RentalUnitListRow::rentableFrom, ascending);
          case RENTABLE_UNTIL -> ListSorting.byValue(RentalUnitListRow::rentableUntil, ascending);
        };
    return primary
        .thenComparing(ListSorting.byText(RentalUnitListRow::propertyName, true))
        .thenComparing(ListSorting.byText(RentalUnitListRow::code, true))
        .thenComparingLong(RentalUnitListRow::id);
  }
}
