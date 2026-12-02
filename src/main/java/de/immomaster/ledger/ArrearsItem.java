package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * The open part of the charges of one month, charge type and due date of a lease (R-14). A monthly
 * charge and a later correction of the same month keep their own due dates, so a retroactive
 * increase is never overdue since the month's original due date (decision
 * 2026-12-01-ledger-negative-charges-and-reference-date, rule 1). Within a month and type, a
 * negative correction first reduces the charge with the latest due date; payments and credits
 * settle the earliest due date first (E-03).
 *
 * @param month month the charges belong to (for a correction: the month it corrects)
 * @param dueDate due date of the charges in this item
 * @param due net amount of those charges after negative corrections of the same month and type
 * @param paid settled by payments (dated on or before the reference date) or credits
 */
public record ArrearsItem(
    YearMonth month, ChargeType type, LocalDate dueDate, Money due, Money paid) {

  public ArrearsItem {
    Objects.requireNonNull(month, "month");
    Objects.requireNonNull(type, "type");
    Objects.requireNonNull(dueDate, "dueDate");
    Objects.requireNonNull(due, "due");
    Objects.requireNonNull(paid, "paid");
  }

  /** The still open part: due minus paid. */
  public Money open() {
    return due.minus(paid);
  }
}
