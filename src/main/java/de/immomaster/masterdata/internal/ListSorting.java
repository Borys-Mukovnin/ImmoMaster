package de.immomaster.masterdata.internal;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

/**
 * Sorting and paging of the small master data lists in memory (3.5). 50 properties and 500 units
 * (3.4) fit easily, and sorting by derived values like the number of units stays simple.
 */
final class ListSorting {

  /** German order of texts: umlauts next to their base letter, case ignored. */
  private static final Collator GERMAN = germanCollator();

  private ListSorting() {}

  /** Texts in German order; empty values come last in both directions. */
  static <T> Comparator<T> byText(Function<T, String> key, boolean ascending) {
    return by(key, GERMAN::compare, ascending);
  }

  /** Values in their natural order; {@code null} comes last in both directions. */
  static <T, V extends Comparable<? super V>> Comparator<T> byValue(
      Function<T, V> key, boolean ascending) {
    return by(key, Comparator.naturalOrder(), ascending);
  }

  /** The requested page of the sorted rows; empty after the last page. */
  static <T> Page<T> page(List<T> sorted, int page, int pageSize) {
    long from = Math.min((long) page * pageSize, sorted.size());
    int to = (int) Math.min(from + pageSize, sorted.size());
    return new PageImpl<>(
        sorted.subList((int) from, to), PageRequest.of(page, pageSize), sorted.size());
  }

  /** Whether the text contains the query, ignoring case; a blank query matches everything. */
  static boolean matches(String query, String... texts) {
    if (query == null || query.isBlank()) {
      return true;
    }
    String needle = query.strip().toLowerCase(Locale.GERMAN);
    for (String text : texts) {
      if (text != null && text.toLowerCase(Locale.GERMAN).contains(needle)) {
        return true;
      }
    }
    return false;
  }

  private static <T, V> Comparator<T> by(
      Function<T, V> key, Comparator<V> order, boolean ascending) {
    Comparator<V> directed = ascending ? order : order.reversed();
    Function<T, V> cleaned = row -> blankToNull(key.apply(row));
    return Comparator.comparing(cleaned, Comparator.nullsLast(directed));
  }

  private static <V> V blankToNull(V value) {
    return value instanceof String text && text.isBlank() ? null : value;
  }

  private static Collator germanCollator() {
    Collator collator = Collator.getInstance(Locale.GERMAN);
    collator.setStrength(Collator.SECONDARY);
    return collator;
  }
}
