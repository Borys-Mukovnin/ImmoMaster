package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Arrears of one lease at a reference date (R-14, F-61): everything due on or before the reference
 * date (inclusive) that is not settled. Reporting derives the alert levels of E-23 from the items,
 * e.g. how many consecutive due dates are open (§ 543 Abs. 2 Nr. 3 BGB). For that rent test only
 * {@link ChargeType#isRent()} items count; a settlement back payment is not rent. Whether an item
 * due exactly on the reference date is already "in Verzug" is reporting's decision.
 *
 * @param items open amounts per month, charge type and due date, ordered by due date, then month,
 *     then type; only items with an open amount &gt; 0 (credits are already applied, decision
 *     2026-12-01-ledger-negative-charges-and-reference-date)
 */
public record Arrears(long leaseId, LocalDate referenceDate, List<ArrearsItem> items) {

  public Arrears {
    Objects.requireNonNull(referenceDate, "referenceDate");
    items =
        items.stream()
            .sorted(
                Comparator.comparing(ArrearsItem::dueDate)
                    .thenComparing(ArrearsItem::month)
                    .thenComparing(ArrearsItem::type))
            .toList();
    for (ArrearsItem item : items) {
      if (!item.open().isPositive()) {
        throw new IllegalArgumentException("item without open amount: " + item);
      }
      if (item.dueDate().isAfter(referenceDate)) {
        throw new IllegalArgumentException("item not yet due: " + item);
      }
    }
  }

  /** No arrears for this lease. */
  public static Arrears none(long leaseId, LocalDate referenceDate) {
    return new Arrears(leaseId, referenceDate, List.of());
  }

  /** Total open amount (R-14). */
  public Money total() {
    return Money.sum(items.stream().map(ArrearsItem::open).toList());
  }

  /**
   * Due date of the oldest open charge, empty without arrears (E-23: notice after due + n days).
   */
  public Optional<LocalDate> oldestOpenDueDate() {
    return items.stream().map(ArrearsItem::dueDate).findFirst();
  }

  public boolean isEmpty() {
    return items.isEmpty();
  }
}
