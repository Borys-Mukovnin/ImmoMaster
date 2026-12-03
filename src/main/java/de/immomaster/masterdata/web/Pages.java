package de.immomaster.masterdata.web;

import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.UnitType;
import jakarta.servlet.http.HttpServletRequest;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Texts and helpers shared by the property and rental unit pages (F-01, F-02, 3.5). */
final class Pages {

  static final String CHECK_INPUT = "Bitte die markierten Eingaben prüfen.";

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

  /** German names of the unit types in the order of F-02, keyed by the enum name. */
  static final Map<String, String> TYPE_LABELS = typeLabels();

  /** The unit types for a selection list. */
  static final List<Option> TYPE_OPTIONS =
      TYPE_LABELS.entrySet().stream().map(e -> new Option(e.getKey(), e.getValue())).toList();

  /** The keys for the base heating costs (E-06) with their meaning (glossary). */
  static final List<Option> ALLOCATION_KEYS =
      List.of(
          new Option(BaseCostAllocationKey.AGT.name(), "AGT – Wohnfläche × Gradtage (Standard)"),
          new Option(BaseCostAllocationKey.NHN.name(), "NHN – Wohnfläche × Nutzungstage"));

  /** The labels of {@link #ALLOCATION_KEYS} by key, for the read-only view. */
  static final Map<String, String> ALLOCATION_KEY_LABELS =
      ALLOCATION_KEYS.stream().collect(Collectors.toMap(Option::value, Option::label));

  private Pages() {}

  /** An entry of a selection list. */
  record Option(String value, String label) {}

  /** A column heading with its sort link. */
  record SortColumn(String label, String sort, String dir, String aria, String mark) {}

  /** Whether the user may change master data (3.3.1). */
  static boolean mayEdit(HttpServletRequest request) {
    return request.isUserInRole("ADMIN") || request.isUserInRole("CLERK");
  }

  /** The column headings; the active one links to the opposite direction. */
  static <C extends Enum<C>> List<SortColumn> columns(
      C[] all, C active, boolean ascending, Function<C, String> label, Function<C, String> param) {
    return Arrays.stream(all)
        .map(c -> {
          if (c != active) {
            return new SortColumn(label.apply(c), param.apply(c), "asc", null, "");
          }
          return ascending
              ? new SortColumn(label.apply(c), param.apply(c), "desc", "ascending", " ▲")
              : new SortColumn(label.apply(c), param.apply(c), "asc", "descending", " ▼");
        })
        .toList();
  }

  private static Map<String, String> typeLabels() {
    Map<String, String> labels = new LinkedHashMap<>();
    labels.put(UnitType.APARTMENT.name(), "Wohnung");
    labels.put(UnitType.GARAGE.name(), "Garage");
    labels.put(UnitType.PARKING_SPACE.name(), "Stellplatz");
    labels.put(UnitType.STORAGE.name(), "Speicher/Keller");
    labels.put(UnitType.OTHER.name(), "Sonstiges");
    return Collections.unmodifiableMap(labels);
  }
}
