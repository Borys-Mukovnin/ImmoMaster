package de.immomaster.ledger.web;

import de.immomaster.common.Money;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.internal.PropertyBalanceRow;
import java.text.Collator;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/** Filtering, sorting, totals and CSV of the balances of a property (F-23, spec 3.5). */
final class PropertyBalancesView {

  static final int PAGE_SIZE = 25;

  private PropertyBalancesView() {}

  /** Filter by the state of the account; same rules as {@link AccountStatementView}. */
  enum State {
    ALL("alle", "alle"),
    ARREARS("rueckstand", "mit Rückstand"),
    CREDIT("guthaben", "mit Guthaben"),
    EVEN("ausgeglichen", "ausgeglichen");

    private final String param;
    private final String label;

    State(String param, String label) {
      this.param = param;
      this.label = label;
    }

    public String param() {
      return param;
    }

    public String label() {
      return label;
    }

    /** Parses the request parameter; unknown or missing values show all. */
    static State parse(String value) {
      return Arrays.stream(values()).filter(s -> s.param.equals(value)).findFirst().orElse(ALL);
    }

    private static State of(LeaseBalance balance) {
      if (balance.arrears().isPositive()) {
        return ARREARS;
      }
      return balance.balance().isPositive() ? CREDIT : EVEN;
    }
  }

  /** The columns of the list; amounts start with the highest value. */
  enum Sort {
    TENANT("Mietpartei", false),
    UNIT("Einheit", false),
    LEASE("Vertrag", false),
    DUE("Soll", true),
    PAID("Bezahlt", true),
    BALANCE("Saldo", true),
    ARREARS("Rückstand", true);

    private final String label;
    private final boolean amount;

    Sort(String label, boolean amount) {
      this.label = label;
      this.amount = amount;
    }

    String param() {
      return name().toLowerCase(Locale.ROOT);
    }

    /** Parses the request parameter; unknown or missing values sort by unit. */
    static Sort parse(String value) {
      return Arrays.stream(values()).filter(s -> s.param().equals(value)).findFirst().orElse(UNIT);
    }

    /** The direction of the request, or the one this column starts with. */
    boolean ascending(String dir) {
      return "asc".equals(dir) || !"desc".equals(dir) && !amount;
    }

    private Comparator<PropertyBalanceRow> comparator() {
      return switch (this) {
        case TENANT -> text(PropertyBalancesView::tenants);
        case UNIT -> text(PropertyBalancesView::units);
        case LEASE -> text(r -> r.lease().leaseNumber());
        case DUE -> Comparator.comparing(r -> r.balance().due());
        case PAID -> Comparator.comparing(r -> r.balance().paid());
        case BALANCE -> Comparator.comparing(r -> r.balance().balance());
        case ARREARS -> Comparator.comparing(r -> r.balance().arrears());
      };
    }

    private static Comparator<PropertyBalanceRow> text(Function<PropertyBalanceRow, String> value) {
      Collator german = Collator.getInstance(Locale.GERMANY);
      return (a, b) -> german.compare(value.apply(a), value.apply(b));
    }
  }

  /** A column header; a click sorts by {@code sort} and {@code dir}. */
  record Column(String label, boolean amount, String sort, String dir, String aria, String mark) {}

  /** A lease as the template shows it. */
  record Row(
      long leaseId,
      String tenants,
      String units,
      String leaseNumber,
      String due,
      String paid,
      String balance,
      boolean negative,
      String arrears,
      boolean hasArrears,
      String state,
      String stateCss) {}

  /** Sums over all matching leases, not only the shown page. */
  record Totals(Money due, Money paid, Money balance, Money arrears) {

    static Totals of(List<PropertyBalanceRow> rows) {
      List<LeaseBalance> balances = rows.stream().map(PropertyBalanceRow::balance).toList();
      return new Totals(
          Money.sum(balances.stream().map(LeaseBalance::due).toList()),
          Money.sum(balances.stream().map(LeaseBalance::paid).toList()),
          Money.sum(balances.stream().map(LeaseBalance::balance).toList()),
          Money.sum(balances.stream().map(LeaseBalance::arrears).toList()));
    }

    public String dueText() {
      return AccountStatementView.signed(due);
    }

    public String balanceText() {
      return AccountStatementView.signed(balance);
    }
  }

  static List<Column> columns(Sort active, boolean ascending) {
    return Arrays.stream(Sort.values())
        .map(s -> {
          boolean next = s == active ? !ascending : s.ascending(null);
          String aria = s != active ? null : ascending ? "ascending" : "descending";
          String mark = s != active ? "" : ascending ? " ▲" : " ▼";
          return new Column(s.label, s.amount, s.param(), next ? "asc" : "desc", aria, mark);
        })
        .toList();
  }

  /** Filters by state and text (party, unit, lease number) and sorts; ties by lease number. */
  static List<PropertyBalanceRow> filterAndSort(
      List<PropertyBalanceRow> rows, State state, String query, Sort sort, boolean ascending) {
    String needle = query == null ? "" : query.strip().toLowerCase(Locale.GERMANY);
    Comparator<PropertyBalanceRow> order = sort.comparator();
    return rows.stream()
        .filter(r -> state == State.ALL || State.of(r.balance()) == state)
        .filter(r ->
            (tenants(r) + "\n" + units(r) + "\n" + r.lease().leaseNumber())
                .toLowerCase(Locale.GERMANY)
                .contains(needle))
        .sorted((ascending ? order : order.reversed()).thenComparing(r -> r.lease().leaseNumber()))
        .toList();
  }

  /** One page, starting at 0; empty after the last one. */
  static List<Row> page(List<PropertyBalanceRow> rows, int page) {
    return rows.stream()
        .skip((long) page * PAGE_SIZE)
        .limit(PAGE_SIZE)
        .map(PropertyBalancesView::row)
        .toList();
  }

  private static Row row(PropertyBalanceRow r) {
    LeaseBalance b = r.balance();
    return new Row(
        r.lease().id(),
        // The link to the account needs a visible text, also without a recorded party.
        r.partyNames().isEmpty() ? "Vertrag " + r.lease().leaseNumber() : tenants(r),
        units(r),
        r.lease().leaseNumber(),
        AccountStatementView.signed(b.due()), // negative after a credit note
        b.paid().format(),
        AccountStatementView.signed(b.balance()),
        b.balance().isNegative(),
        b.arrears().format(),
        b.arrears().isPositive(),
        switch (State.of(b)) {
          case ARREARS -> "Rückstand";
          case CREDIT -> "Guthaben";
          default -> "ausgeglichen";
        },
        AccountStatementView.balanceCss(b));
  }

  private static String tenants(PropertyBalanceRow r) {
    return String.join(", ", r.partyNames());
  }

  private static String units(PropertyBalanceRow r) {
    return String.join(", ", r.unitCodes());
  }

  /** The matching leases and their sums as CSV, in the format of the account statement. */
  static String csv(List<PropertyBalanceRow> rows, String property, LocalDate referenceDate) {
    StringBuilder out = new StringBuilder();
    out.append("Salden;").append(AccountStatementView.cell(property)).append('\n');
    out.append("Stichtag;")
        .append(referenceDate.format(AccountStatementView.GERMAN_DATE))
        .append('\n');
    out.append("Mietpartei;Einheit;Vertrag;Soll;Bezahlt;Saldo;Rückstand\n");
    for (PropertyBalanceRow r : rows) {
      out.append(AccountStatementView.cell(tenants(r)))
          .append(';')
          .append(AccountStatementView.cell(units(r)))
          .append(';')
          .append(AccountStatementView.cell(r.lease().leaseNumber()));
      LeaseBalance b = r.balance();
      amounts(out, b.due(), b.paid(), b.balance(), b.arrears());
    }
    Totals t = Totals.of(rows);
    out.append("Summe;;");
    amounts(out, t.due(), t.paid(), t.balance(), t.arrears());
    return out.toString();
  }

  private static void amounts(StringBuilder out, Money... amounts) {
    for (Money amount : amounts) {
      out.append(';').append(AccountStatementView.number(amount));
    }
    out.append('\n');
  }
}
