package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * The open part of one month and charge type of a lease (R-14). Monthly charges and corrections of
 * the same month and type are netted into one item.
 *
 * @param month month the charges belong to
 * @param dueDate earliest due date among the netted charges
 * @param due net amount of the charges of this month and type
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
