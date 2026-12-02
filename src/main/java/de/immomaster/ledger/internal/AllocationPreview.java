package de.immomaster.ledger.internal;

import de.immomaster.common.Money;
import de.immomaster.ledger.ChargeType;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * How a payment would be allocated (UC-07 step 3), for the payment form.
 *
 * @param lines the charges it would settle, oldest due date first
 * @param credit what would be left as credit (UC-07 3a), 0 if nothing
 */
public record AllocationPreview(List<Line> lines, Money credit) {

  /** One charge and the part of the payment that settles it. */
  public record Line(YearMonth month, ChargeType type, LocalDate dueDate, Money amount) {}
}
