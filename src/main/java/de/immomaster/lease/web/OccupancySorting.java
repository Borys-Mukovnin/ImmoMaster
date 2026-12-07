package de.immomaster.lease.web;

import java.text.Collator;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Function;

/**
 * German text order for the occupancy list (spec 3.5), like the master data lists: umlauts sort
 * next to their base letter, case is ignored, and blank values come last in both directions.
 */
final class OccupancySorting {

  private static final Collator GERMAN = germanCollator();

  private OccupancySorting() {}

  /** Texts in German order; blank values come last in both directions. */
  static <T> Comparator<T> byText(Function<T, String> key, boolean ascending) {
    Comparator<String> directed = ascending ? GERMAN::compare : (a, b) -> GERMAN.compare(b, a);
    return Comparator.comparing(row -> blankToNull(key.apply(row)), Comparator.nullsLast(directed));
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }

  private static Collator germanCollator() {
    Collator collator = Collator.getInstance(Locale.GERMAN);
    collator.setStrength(Collator.SECONDARY);
    return collator;
  }
}
