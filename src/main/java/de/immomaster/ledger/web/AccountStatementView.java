package de.immomaster.ledger.web;

import de.immomaster.common.Money;
import de.immomaster.common.iban.Iban;
import de.immomaster.lease.LeaseSummary;
import de.immomaster.lease.MonthlyRentComponent;
import de.immomaster.ledger.ArrearsItem;
import de.immomaster.ledger.ChargeOrigin;
import de.immomaster.ledger.ChargeType;
import de.immomaster.ledger.LeaseBalance;
import de.immomaster.ledger.internal.AccountStatementData;
import de.immomaster.ledger.internal.Charge;
import de.immomaster.ledger.internal.Payment;
import de.immomaster.ledger.internal.PaymentAllocation;
import de.immomaster.masterdata.RentalUnitSummary;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** View model of the account statement (F-23, figure 8): journal, lines, payments and cards. */
final class AccountStatementView {

  static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
  static final DateTimeFormatter GERMAN_MONTH = DateTimeFormatter.ofPattern("MM/yyyy");
  static final int PAGE_SIZE = 25;

  // Bootstrap colours of the badges
  private static final String BADGE_NEUTRAL = "bg-secondary-subtle text-secondary-emphasis";
  private static final String BADGE_GOOD = "bg-success-subtle text-success-emphasis";
  private static final String BADGE_PARTIAL = "bg-warning-subtle text-warning-emphasis";
  private static final String BADGE_BAD = "bg-danger-subtle text-danger-emphasis";
  private static final String BADGE_CREDIT = "bg-primary-subtle text-primary-emphasis";

  /**
   * IBAN-like text: country code, check digits and 11–30 upper-case letters or digits, optionally
   * grouped by spaces (same rule as the unassigned payments alert in reporting).
   */
  private static final Pattern IBAN_LIKE =
      Pattern.compile("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]){11,30}\\b");

  /** Short labels for booking texts and allocation details. */
  private static final Map<ChargeType, String> SHORT = new EnumMap<>(ChargeType.class);

  /** Full labels for the conditions card and the lines tab (glossary). */
  private static final Map<ChargeType, String> LONG = new EnumMap<>(ChargeType.class);

  static {
    SHORT.put(ChargeType.BASE_RENT, "Kaltmiete");
    SHORT.put(ChargeType.ADDITIONAL_RENT, "Zusatzmiete");
    SHORT.put(ChargeType.PREPAYMENT_OPERATING, "VZ Betriebskosten");
    SHORT.put(ChargeType.PREPAYMENT_HEATING, "VZ Heizkosten");
    SHORT.put(ChargeType.PREPAYMENT_UTILITIES, "VZ Hausstrom/Wasser");
    SHORT.put(ChargeType.SETTLEMENT_BALANCE, "Abrechnungssaldo");
    LONG.put(ChargeType.BASE_RENT, "Kaltmiete");
    LONG.put(ChargeType.ADDITIONAL_RENT, "Zusatzmiete");
    LONG.put(ChargeType.PREPAYMENT_OPERATING, "Vorauszahlung Betriebskosten");
    LONG.put(ChargeType.PREPAYMENT_HEATING, "Vorauszahlung Heizkosten");
    LONG.put(ChargeType.PREPAYMENT_UTILITIES, "Vorauszahlung Hausstrom/Wasser");
    LONG.put(ChargeType.SETTLEMENT_BALANCE, "Abrechnungssaldo");
  }

  /** Filter of the journal by side. */
  enum Side {
    ALL,
    DEBIT,
    CREDIT;

    static Side parse(String value) {
      if ("soll".equalsIgnoreCase(value)) {
        return DEBIT;
      }
      if ("haben".equalsIgnoreCase(value)) {
        return CREDIT;
      }
      return ALL;
    }

    String param() {
      return switch (this) {
        case ALL -> "alle";
        case DEBIT -> "soll";
        case CREDIT -> "haben";
      };
    }
  }

  /**
   * One booking of the journal. {@code balance} is the running balance of the whole account after
   * this booking: payments minus charges, so negative means the tenant owes money.
   */
  record JournalRow(
      LocalDate date,
      String text,
      String detail,
      String kind,
      String kindCss,
      Money debit,
      Money credit,
      Money balance) {}

  /** A journal row as the template shows it. */
  record Line(
      String date,
      String text,
      String detail,
      String kind,
      String kindCss,
      String debit,
      String credit,
      String balance,
      boolean negative) {

    static Line of(JournalRow r) {
      return new Line(
          r.date().format(GERMAN_DATE),
          r.text(),
          r.detail(),
          r.kind(),
          r.kindCss(),
          r.debit().isZero() ? "" : r.debit().format(),
          r.credit().isZero() ? "" : r.credit().format(),
          signed(r.balance()),
          r.balance().isNegative());
    }
  }

  /**
   * The journal for one period and filter: one page of display rows, all matching rows (for the CSV
   * export), and the sums.
   */
  record Journal(
      List<Line> rows,
      List<JournalRow> matching,
      int totalRows,
      int page,
      boolean hasOpening,
      String opening,
      String sumDebit,
      String sumCredit,
      String closing,
      boolean closingNegative) {}

  /** Due and paid of one month, component and due date at the reference date (F-23, R-14). */
  record LineRow(
      String month,
      String type,
      String dueDate,
      String due,
      String paid,
      String open,
      boolean hasOpen) {}

  /** Sums of the lines tab. */
  record LineTotals(String due, String paid, String open) {}

  /** A payment with what it settled. */
  record PaymentRow(
      String date,
      String iban,
      String remittance,
      String amount,
      String allocated,
      String unallocated) {}

  /** A label and an amount of a card. */
  record CardRow(String label, String amount) {}

  private AccountStatementView() {}

  // ---------------------------------------------------------------- journal

  /** All bookings of the lease in date order with the running balance. */
  static List<JournalRow> journal(AccountStatementData data) {
    List<Entry> entries = new ArrayList<>();
    entries.addAll(chargeEntries(data.charges()));
    for (Payment payment : data.payments()) {
      entries.add(paymentEntry(payment, data));
    }
    entries.sort(
        Comparator.comparing(Entry::date)
            .thenComparing(Entry::order)
            .thenComparing(Entry::sortKey));
    List<JournalRow> rows = new ArrayList<>();
    Money balance = Money.ZERO;
    for (Entry e : entries) {
      balance = balance.plus(e.credit()).minus(e.debit());
      rows.add(
          new JournalRow(
              e.date(),
              e.text(),
              e.detail(),
              e.kind(),
              e.kindCss(),
              e.debit(),
              e.credit(),
              balance));
    }
    return rows;
  }

  /**
   * The bookings of a period, filtered by side and text, one page of them. Running balances stay
   * those of the whole account; the opening balance is the balance before {@code from}. Pages start
   * at 0; a page after the last one is empty.
   */
  static Journal filter(
      List<JournalRow> all, LocalDate from, LocalDate to, Side side, String query, int page) {
    Money opening = Money.ZERO;
    boolean hasOpening = false;
    Money closing = Money.ZERO;
    List<JournalRow> inPeriod = new ArrayList<>();
    for (JournalRow row : all) {
      if (row.date().isBefore(from)) {
        opening = row.balance();
        hasOpening = true;
        closing = opening;
      } else if (!row.date().isAfter(to)) {
        inPeriod.add(row);
        closing = row.balance();
      }
    }
    String needle = query == null ? "" : query.strip().toLowerCase(Locale.GERMANY);
    List<JournalRow> matching =
        inPeriod.stream()
            .filter(r -> side != Side.DEBIT || !r.debit().isZero())
            .filter(r -> side != Side.CREDIT || !r.credit().isZero())
            .filter(r ->
                needle.isEmpty()
                    || (r.text() + " " + r.detail()).toLowerCase(Locale.GERMANY).contains(needle))
            .toList();
    int current = Math.max(page, 0);
    List<Line> shown =
        matching.stream().skip((long) current * PAGE_SIZE).limit(PAGE_SIZE).map(Line::of).toList();
    return new Journal(
        shown,
        matching,
        matching.size(),
        current,
        hasOpening,
        signed(opening),
        Money.sum(matching.stream().map(JournalRow::debit).toList()).format(),
        Money.sum(matching.stream().map(JournalRow::credit).toList()).format(),
        signed(closing),
        closing.isNegative());
  }

  /**
   * Charges grouped into bookings: the monthly charges of a month, the corrections of a month and
   * due date, the lines of one settlement release.
   */
  private static List<Entry> chargeEntries(List<Charge> charges) {
    Map<String, List<Charge>> groups = new LinkedHashMap<>();
    for (Charge c : charges) {
      String key =
          switch (c.getOrigin()) {
            case MONTHLY -> "M/" + c.getMonth();
            case CORRECTION -> "C/" + c.getMonth() + "/" + c.getDueDate();
            case SETTLEMENT -> "S/" + c.getSettlementPeriodId() + "/" + c.getReleaseNumber();
          };
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
    }
    List<Entry> entries = new ArrayList<>();
    groups.forEach((key, group) -> entries.add(chargeEntry(key, group)));
    return entries;
  }

  /** The units for the page header (figure 8), e.g. "Einheit EG_R (79 m²)"; null if none. */
  static String unitsText(List<RentalUnitSummary> units) {
    if (units.isEmpty()) {
      return null;
    }
    return (units.size() == 1 ? "Einheit " : "Einheiten ")
        + units.stream().map(AccountStatementView::unitText).collect(Collectors.joining(", "));
  }

  private static String unitText(RentalUnitSummary unit) {
    if (unit.livingArea() == null) {
      return unit.code();
    }
    String area = unit.livingArea().stripTrailingZeros().toPlainString().replace('.', ',');
    return unit.code() + " (" + area + " m²)";
  }

  private static Entry chargeEntry(String key, List<Charge> group) {
    Charge first = group.getFirst();
    Money total = Money.sum(group.stream().map(Charge::getAmount).toList());
    LocalDate date;
    String text;
    String detail;
    switch (first.getOrigin()) {
      case MONTHLY -> {
        // F-20: booked by the scheduler on the 1st of the month.
        date = first.getMonth().atDay(1);
        text = "Sollstellung " + first.getMonth().format(GERMAN_MONTH);
        detail = components(group);
      }
      case CORRECTION -> {
        date = first.getDueDate();
        text = "Korrektur " + first.getMonth().format(GERMAN_MONTH);
        detail = components(group);
      }
      default -> {
        date = group.stream().map(Charge::getDueDate).min(LocalDate::compareTo).orElseThrow();
        text = "Betriebskostenabrechnung (Freigabe " + first.getReleaseNumber() + ")";
        detail = settlementDetail(group);
      }
    }
    boolean credit = total.isNegative();
    return new Entry(
        date,
        0,
        key,
        text,
        detail,
        credit ? "Gutschrift" : "Soll",
        credit ? BADGE_CREDIT : BADGE_NEUTRAL,
        credit ? Money.ZERO : total,
        credit ? total.negate() : Money.ZERO);
  }

  /** "Kaltmiete 580,00 € · VZ Betriebskosten 230,00 €" in charge type order. */
  private static String components(List<Charge> group) {
    Map<ChargeType, Money> byType = new EnumMap<>(ChargeType.class);
    group.forEach(c -> byType.merge(c.getChargeType(), c.getAmount(), Money::plus));
    return byType.entrySet().stream()
        .filter(e -> !e.getValue().isZero())
        .map(e -> SHORT.get(e.getKey()) + " " + e.getValue().format())
        .collect(Collectors.joining(" · "));
  }

  private static String settlementDetail(List<Charge> group) {
    Money balance =
        Money.sum(
            group.stream()
                .filter(c -> c.getChargeType() == ChargeType.SETTLEMENT_BALANCE)
                .map(Charge::getAmount)
                .toList());
    Money closing =
        Money.sum(
            group.stream()
                .filter(c -> c.getChargeType().isPrepayment())
                .map(Charge::getAmount)
                .toList());
    List<String> parts = new ArrayList<>();
    if (balance.isPositive()) {
      parts.add("Nachzahlung " + balance.format());
    } else if (balance.isNegative()) {
      parts.add("Guthaben " + balance.negate().format());
    }
    if (closing.isNegative()) {
      parts.add("offene Vorauszahlungen abgeschlossen " + closing.negate().format());
    } else if (closing.isPositive()) {
      parts.add("Abschluss offener Vorauszahlungen zurückgenommen " + closing.format());
    }
    return String.join(" · ", parts);
  }

  private static Entry paymentEntry(Payment payment, AccountStatementData data) {
    List<PaymentAllocation> rows = data.allocations().getOrDefault(payment.getId(), List.of());
    Money allocated = Money.sum(rows.stream().map(PaymentAllocation::getAmount).toList());
    Money rest = payment.getAmount().minus(allocated);
    String kind;
    String css;
    if (rest.isZero()) {
      kind = "zugeordnet";
      css = BADGE_GOOD;
    } else if (allocated.isZero()) {
      kind = "Guthaben";
      css = BADGE_CREDIT;
    } else {
      kind = "teilweise zugeordnet";
      css = BADGE_PARTIAL;
    }
    String remittance = remittance(payment);
    String text = remittance.isEmpty() ? "Zahlung" : "Zahlung „" + remittance + "“";
    return new Entry(
        payment.getPaymentDate(),
        1,
        "P/" + payment.getId(),
        text,
        allocationText(rows, rest, data),
        kind,
        css,
        Money.ZERO,
        payment.getAmount());
  }

  /**
   * The remittance info without IBANs: payers sometimes type theirs into the free text, and the
   * page and its export never show one in clear text (spec 3.3.1). Empty if there is none.
   */
  private static String remittance(Payment payment) {
    String text = payment.getRemittanceInfo();
    return text == null
        ? ""
        : IBAN_LIKE.matcher(text.strip().replaceAll("\\s+", " ")).replaceAll("[IBAN]");
  }

  /** "verrechnet: VZ Betriebskosten 230,00 € → Kaltmiete 580,00 €" in allocation order. */
  static String allocationText(
      List<PaymentAllocation> rows, Money unallocated, AccountStatementData data) {
    List<String> parts = new ArrayList<>();
    rows.stream()
        .sorted(
            Comparator.comparing(
                    (PaymentAllocation a) -> data.chargesById().get(a.getChargeId()).getDueDate())
                .thenComparing(a -> rank(data.chargesById().get(a.getChargeId()), data)))
        .forEach(a -> {
          Charge c = data.chargesById().get(a.getChargeId());
          String month =
              c.getOrigin() == ChargeOrigin.SETTLEMENT
                  ? ""
                  : " " + c.getMonth().format(GERMAN_MONTH);
          parts.add(SHORT.get(c.getChargeType()) + month + " " + a.getAmount().format());
        });
    String text = parts.isEmpty() ? "" : "verrechnet: " + String.join(" → ", parts);
    if (unallocated.isPositive()) {
      text = (text.isEmpty() ? "" : text + " · ") + "Guthaben " + unallocated.format();
    }
    return text;
  }

  private static int rank(Charge c, AccountStatementData data) {
    int index = data.allocationOrder().indexOf(c.getChargeType());
    return index < 0 ? Integer.MAX_VALUE : index;
  }

  private record Entry(
      LocalDate date,
      int order,
      String sortKey,
      String text,
      String detail,
      String kind,
      String kindCss,
      Money debit,
      Money credit) {}

  // ---------------------------------------------------------------- lines and payments tabs

  /** Lines whose month lies in the period, in month, type and due date order. */
  static List<ArrearsItem> linesIn(List<ArrearsItem> lines, LocalDate from, LocalDate to) {
    YearMonth first = YearMonth.from(from);
    YearMonth last = YearMonth.from(to);
    return lines.stream()
        .filter(l -> !l.month().isBefore(first) && !l.month().isAfter(last))
        .sorted(
            Comparator.comparing(ArrearsItem::month)
                .thenComparing(ArrearsItem::type)
                .thenComparing(ArrearsItem::dueDate))
        .toList();
  }

  static List<LineRow> lineRows(List<ArrearsItem> lines) {
    return lines.stream()
        .map(l ->
            new LineRow(
                l.month().format(GERMAN_MONTH),
                LONG.get(l.type()),
                l.dueDate().format(GERMAN_DATE),
                l.due().format(),
                l.paid().format(),
                l.open().format(),
                l.open().isPositive()))
        .toList();
  }

  static LineTotals lineTotals(List<ArrearsItem> lines) {
    Money due = Money.sum(lines.stream().map(ArrearsItem::due).toList());
    Money paid = Money.sum(lines.stream().map(ArrearsItem::paid).toList());
    return new LineTotals(due.format(), paid.format(), due.minus(paid).format());
  }

  /** Payments dated in the period, newest first; IBANs masked as on the whole page. */
  static List<PaymentRow> paymentRows(AccountStatementData data, LocalDate from, LocalDate to) {
    return data.payments().stream()
        .filter(p -> !p.getPaymentDate().isBefore(from) && !p.getPaymentDate().isAfter(to))
        .sorted(Comparator.comparing(Payment::getPaymentDate).reversed())
        .map(p -> {
          List<PaymentAllocation> rows = data.allocations().getOrDefault(p.getId(), List.of());
          Money allocated = Money.sum(rows.stream().map(PaymentAllocation::getAmount).toList());
          Money rest = p.getAmount().minus(allocated);
          return new PaymentRow(
              p.getPaymentDate().format(GERMAN_DATE),
              p.getPayerIban() == null ? "–" : Iban.mask(p.getPayerIban()),
              remittance(p),
              p.getAmount().format(),
              allocationText(rows, Money.ZERO, data),
              rest.isZero() ? "" : rest.format());
        })
        .toList();
  }

  // ---------------------------------------------------------------- cards

  /** Balance at the reference date: paid minus due, negative means the tenant owes money. */
  static Money balance(LeaseBalance balance) {
    return balance.paid().minus(balance.due());
  }

  /** "ausgeglichen", "Rückstand 50,00 €" or "Guthaben 20,00 €" (R-14). */
  static String balanceState(LeaseBalance balance) {
    if (balance.arrears().isPositive()) {
      return "Rückstand " + balance.arrears().format();
    }
    Money saldo = balance(balance);
    return saldo.isPositive() ? "Guthaben " + saldo.format() : "ausgeglichen";
  }

  static String balanceCss(LeaseBalance balance) {
    if (balance.arrears().isPositive()) {
      return BADGE_BAD;
    }
    return balance(balance).isPositive() ? BADGE_CREDIT : BADGE_GOOD;
  }

  /** Current rent components with full labels, and the gross rent (Warmmiete) as last row. */
  static List<CardRow> conditions(List<MonthlyRentComponent> components) {
    Map<ChargeType, Money> byType = new EnumMap<>(ChargeType.class);
    for (MonthlyRentComponent c : components) {
      byType.merge(ChargeType.valueOf(c.type().name()), c.monthlyAmount(), Money::plus);
    }
    List<CardRow> rows = new ArrayList<>();
    byType.forEach((type, amount) -> rows.add(new CardRow(LONG.get(type), amount.format())));
    return rows;
  }

  static String grossRent(List<MonthlyRentComponent> components) {
    return Money.sum(components.stream().map(MonthlyRentComponent::monthlyAmount).toList())
        .format();
  }

  /** Derived lease status on the reference date. */
  static String leaseStatus(LeaseSummary lease, LocalDate referenceDate) {
    if (referenceDate.isBefore(lease.startDate())) {
      return "KÜNFTIG";
    }
    if (lease.endDate() != null && lease.endDate().isBefore(referenceDate)) {
      return "BEENDET";
    }
    return "AKTIV";
  }

  /** The payer IBAN masked for every role on this page (spec 3.3.1, figure 8). */
  static String payerIban(String iban) {
    return iban == null ? "–" : Iban.mask(iban);
  }

  /** "Zahlungen ohne Tilgungsbestimmung werden zuerst auf … dann auf … verrechnet (E-03)." */
  static String allocationNote(List<ChargeType> order) {
    List<String> labels =
        order.stream().filter(ChargeType::isRent).map(SHORT::get).filter(Objects::nonNull).toList();
    if (labels.isEmpty()) {
      return "";
    }
    String sequence =
        labels.size() == 1
            ? labels.getFirst()
            : String.join(", ", labels.subList(0, labels.size() - 1))
                + " und zuletzt "
                + labels.getLast();
    return "Zahlungen ohne Tilgungsbestimmung werden in dieser Reihenfolge verrechnet: "
        + sequence
        + " (§ 366 BGB, E-03).";
  }

  // ---------------------------------------------------------------- CSV

  /** The journal rows as CSV (';'-separated, German number format, like the other exports). */
  static String csv(List<JournalRow> rows, String title, LocalDate from, LocalDate to) {
    StringBuilder out = new StringBuilder();
    out.append("Kontoauszug;").append(cell(title)).append('\n');
    out.append("Zeitraum;")
        .append(from.format(GERMAN_DATE))
        .append(" – ")
        .append(to.format(GERMAN_DATE))
        .append('\n');
    out.append("Datum;Buchung;Details;Art;Soll;Haben;Saldo\n");
    for (JournalRow r : rows) {
      out.append(r.date().format(GERMAN_DATE))
          .append(';')
          .append(cell(r.text()))
          .append(';')
          .append(cell(r.detail()))
          .append(';')
          .append(cell(r.kind()))
          .append(';')
          .append(number(r.debit()))
          .append(';')
          .append(number(r.credit()))
          .append(';')
          .append(number(r.balance()))
          .append('\n');
    }
    return out.toString();
  }

  static String number(Money amount) {
    return amount.format().replace(" €", "");
  }

  /** Quotes a cell and neutralises leading formula characters (CSV injection). */
  static String cell(String value) {
    String v = value == null ? "" : value;
    if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) {
      v = "'" + v;
    }
    return "\"" + v.replace("\"", "\"\"") + "\"";
  }

  /** "−810,00 €" with a real minus sign for negative amounts, as in figure 8. */
  static String signed(Money amount) {
    return amount.isNegative() ? "−" + amount.negate().format() : amount.format();
  }
}
