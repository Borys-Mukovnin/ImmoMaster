package de.immomaster.masterdata.internal;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.JpaSort;

/** Sortable columns of the person list (3.5). */
public enum PersonListColumn {
  NUMBER("Personennummer", "lower(p.personNumber)"),
  NAME("Name", "lower(p.lastName)", "lower(coalesce(p.firstName, ''))"),
  CITY("Ort", "lower(p.city)"),
  PHONE("Telefon", "coalesce(p.phone, p.mobile)"),
  EMAIL("E-Mail", "lower(p.email)");

  private final String label;
  private final List<String> expressions;

  PersonListColumn(String label, String... expressions) {
    this.label = label;
    this.expressions = List.of(expressions);
  }

  /** The column for a request parameter; NAME for a missing or unknown value. */
  public static PersonListColumn parse(String param) {
    return Arrays.stream(values()).filter(c -> c.param().equals(param)).findFirst().orElse(NAME);
  }

  public String param() {
    return name().toLowerCase(Locale.ROOT);
  }

  public String label() {
    return label;
  }

  /**
   * Empty values come last in both directions. Rows with the same value are sorted by name, then
   * ID, so the pages never overlap.
   */
  Sort sort(boolean ascending) {
    List<String> ties =
        Stream.concat(NAME.expressions.stream(), Stream.of("p.id"))
            .filter(e -> !expressions.contains(e))
            .toList();
    String emptyLast = "case when " + expressions.getFirst() + " is null then 1 else 0 end";
    return JpaSort.unsafe(Sort.Direction.ASC, emptyLast)
        .and(JpaSort.unsafe(ascending ? Sort.Direction.ASC : Sort.Direction.DESC, expressions))
        .and(JpaSort.unsafe(Sort.Direction.ASC, ties));
  }
}
