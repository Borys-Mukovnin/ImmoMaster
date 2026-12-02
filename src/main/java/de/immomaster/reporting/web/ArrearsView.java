package de.immomaster.reporting.web;

import de.immomaster.common.Money;
import de.immomaster.reporting.AlertLevel;
import de.immomaster.reporting.ArrearsEntry;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Filtering, sorting, paging and CSV of the arrears list (F-61, spec 3.5: sortable, filterable, 25
 * per page, CSV export).
 */
final class ArrearsView {

  static final int PAGE_SIZE = 25;
  static final int CARD_SIZE = 5;

  private ArrearsView() {}

  /** The sortable columns; each has the direction a click on it starts with. */
  enum Sort {
    LEVEL(false),
    AMOUNT(false),
    SINCE(true);

    private final boolean ascendingByDefault;

    Sort(boolean ascendingByDefault) {
      this.ascendingByDefault = ascendingByDefault;
    }

    boolean ascendingByDefault() {
      return ascendingByDefault;
    }

    String param() {
      return name().toLowerCase(Locale.ROOT);
    }

    /** Parses the request parameter; unknown or missing values sort by level. */
    static Sort parse(String value) {
      if (value != null) {
        for (Sort sort : values()) {
          if (sort.param().equalsIgnoreCase(value.strip())) {
            return sort;
          }
        }
      }
      return LEVEL;
    }

    private Comparator<ArrearsEntry> ascending() {
      return switch (this) {
        case LEVEL -> Comparator.comparing(ArrearsEntry::level);
        case AMOUNT -> Comparator.comparing(ArrearsEntry::amount);
        case SINCE -> Comparator.comparing(ArrearsEntry::oldestOpenDueDate);
      };
    }
  }

  /** One row of the list or the dashboard card, formatted for German UI. */
  record Row(
      long leaseId,
      String partyName,
      String unitCodes,
      String leaseNumber,
      String amount,
      String since,
      String levelLabel,
      String levelCss) {}

  /** One page of rows. {@code page} is 1-based. */
  record Page(List<Row> rows, int page, int totalPages, int totalRows) {

    public boolean hasPrevious() {
      return page > 1;
    }

    public boolean hasNext() {
      return page < totalPages;
    }
  }

  /**
   * Filters by level and sorts. Equal values keep the service order (level, amount, lease number),
   * because the sort is stable.
   *
   * @param level only this level, {@code null} for all
   */
  static List<ArrearsEntry> filterAndSort(
      List<ArrearsEntry> entries, AlertLevel level, Sort sort, boolean ascending) {
    Comparator<ArrearsEntry> order = ascending ? sort.ascending() : sort.ascending().reversed();
    return entries.stream()
        .filter(entry -> level == null || entry.level() == level)
        .sorted(order)
        .toList();
  }

  /** The requested page; a page beyond the last shows the last one. */
  static Page page(List<ArrearsEntry> entries, int requestedPage) {
    int totalPages = Math.max(1, (entries.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    int page = Math.min(Math.max(1, requestedPage), totalPages);
    int from = (page - 1) * PAGE_SIZE;
    int to = Math.min(entries.size(), from + PAGE_SIZE);
    return new Page(rows(entries.subList(from, to)), page, totalPages, entries.size());
  }

  /** The first rows for the dashboard card "Rückstände" (figure 7), in service order. */
  static List<Row> card(List<ArrearsEntry> entries) {
    return rows(entries.subList(0, Math.min(CARD_SIZE, entries.size())));
  }

  static List<Row> rows(List<ArrearsEntry> entries) {
    return entries.stream().map(ArrearsView::row).toList();
  }

  private static Row row(ArrearsEntry entry) {
    return new Row(
        entry.leaseId(),
        // A lease without a main tenant has no name; the link must still have a visible text.
        entry.partyName().isBlank() ? "Vertrag " + entry.leaseNumber() : entry.partyName(),
        entry.unitCodes(),
        entry.leaseNumber(),
        entry.amount().format(),
        DashboardView.GERMAN_DATE.format(entry.oldestOpenDueDate()),
        entry.level().label(),
        switch (entry.level()) {
          case CRITICAL -> "level-critical";
          case WARNING -> "level-warning";
          case INFO -> "level-info";
        });
  }

  /**
   * The filtered list as CSV for Excel: {@code ;}-separated, German decimal comma without thousands
   * separator. Names come from user input, so they are protected against CSV injection. The caller
   * adds the UTF-8 BOM.
   */
  static String csv(List<ArrearsEntry> entries, String scopeName, LocalDate referenceDate) {
    List<String[]> rows = new ArrayList<>();
    rows.add(new String[] {"Liegenschaft", DashboardView.csvText(scopeName)});
    rows.add(new String[] {"Stichtag", DashboardView.GERMAN_DATE.format(referenceDate)});
    rows.add(new String[] {"Mietpartei", "Einheit", "Vertrag", "Betrag (€)", "seit", "Stufe"});
    for (ArrearsEntry entry : entries) {
      rows.add(
          new String[] {
            DashboardView.csvText(entry.partyName()),
            DashboardView.csvText(entry.unitCodes()),
            DashboardView.csvText(entry.leaseNumber()),
            plain(entry.amount()),
            DashboardView.GERMAN_DATE.format(entry.oldestOpenDueDate()),
            entry.level().label()
          });
    }
    StringBuilder out = new StringBuilder();
    for (String[] row : rows) {
      for (int i = 0; i < row.length; i++) {
        if (i > 0) {
          out.append(';');
        }
        out.append(DashboardView.csvField(row[i]));
      }
      out.append("\r\n");
    }
    return out.toString();
  }

  private static String plain(Money amount) {
    return amount.rounded().amount().toPlainString().replace('.', ',');
  }
}
