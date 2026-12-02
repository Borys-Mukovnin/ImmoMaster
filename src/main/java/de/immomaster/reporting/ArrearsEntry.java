package de.immomaster.reporting;

import de.immomaster.common.Money;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One lease in the arrears list (F-61) with its level per E-23.
 *
 * @param leaseId the lease
 * @param leaseNumber the lease number, e.g. {@code V-2017-001}
 * @param propertyId the property the arrears belong to
 * @param partyName the main tenant(s) on the reference date (or at the lease end), e.g.
 *     "Mietergemeinschaft2"
 * @param unitCodes the codes of the units held then, e.g. "OG2_R"
 * @param amount the overdue amount (R-14): open charges due before the reference date
 * @param oldestOpenDueDate due date of the oldest overdue charge
 * @param level Hinweis, Warnung or kritisch (E-23)
 */
public record ArrearsEntry(
    long leaseId,
    String leaseNumber,
    long propertyId,
    String partyName,
    String unitCodes,
    Money amount,
    LocalDate oldestOpenDueDate,
    AlertLevel level) {

  public ArrearsEntry {
    Objects.requireNonNull(leaseNumber, "leaseNumber");
    Objects.requireNonNull(partyName, "partyName");
    Objects.requireNonNull(unitCodes, "unitCodes");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(oldestOpenDueDate, "oldestOpenDueDate");
    Objects.requireNonNull(level, "level");
    if (!amount.isPositive()) {
      throw new IllegalArgumentException("amount must be positive, was " + amount);
    }
  }
}
