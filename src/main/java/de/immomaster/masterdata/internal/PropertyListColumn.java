package de.immomaster.masterdata.internal;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;

/** Sortable columns of the property list (3.5). */
public enum PropertyListColumn {
  CODE("Kürzel"),
  NAME("Bezeichnung"),
  ADDRESS("Anschrift"),
  UNITS("Einheiten"),
  AREA("Gesamtwohnfläche"),
  STATUS("Status");

  private final String label;

  PropertyListColumn(String label) {
    this.label = label;
  }

  /** The column for a request parameter; NAME for a missing or unknown value. */
  public static PropertyListColumn parse(String param) {
    return Arrays.stream(values()).filter(c -> c.param().equals(param)).findFirst().orElse(NAME);
  }

  public String param() {
    return name().toLowerCase(Locale.ROOT);
  }

  public String label() {
    return label;
  }

  /** Rows with the same value are sorted by name, then ID, so the pages never overlap. */
  Comparator<PropertyListRow> order(boolean ascending) {
    Comparator<PropertyListRow> primary =
        switch (this) {
          case CODE -> ListSorting.byText(PropertyListRow::code, ascending);
          case NAME -> ListSorting.byText(PropertyListRow::name, ascending);
          case ADDRESS -> ListSorting.byText(PropertyListRow::address, ascending);
          case UNITS -> ListSorting.byValue(PropertyListRow::units, ascending);
          case AREA -> ListSorting.byValue(PropertyListRow::totalLivingArea, ascending);
          // active before deactivated when ascending
          case STATUS -> ListSorting.byValue(row -> !row.active(), ascending);
        };
    return primary
        .thenComparing(ListSorting.byText(PropertyListRow::name, true))
        .thenComparingLong(PropertyListRow::id);
  }
}
