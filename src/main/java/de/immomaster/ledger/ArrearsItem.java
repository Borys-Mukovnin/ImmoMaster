package de.immomaster.ledger;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * One charge that is due and not (fully) paid (R-14).
 *
 * @param month month the charge belongs to
 * @param due the charge amount
 * @param paid payments allocated to the charge so far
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

  /** The still open part of the charge: due minus paid. */
  public Money open() {
    return due.minus(paid);
  }
}
