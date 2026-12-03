package de.immomaster.settlement;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import java.util.Objects;

/**
 * The result of one party (lease) in a calculated settlement period (F-44, figure 6).
 *
 * @param leaseId the lease
 * @param usage the usage period within the settlement period
 * @param usageDays the days of usage
 * @param costShare the party's cost share, rounded (R-12)
 * @param prepaymentPaid the prepayments paid (VZ_IST, F-43)
 * @param balance prepayments paid − cost share: positive is a credit (Guthaben), negative an
 *     additional payment (Nachzahlung)
 */
public record PartyResult(
    long leaseId,
    DateRange usage,
    int usageDays,
    Money costShare,
    Money prepaymentPaid,
    Money balance) {

  /** Checks for nulls. */
  public PartyResult {
    Objects.requireNonNull(usage, "usage");
    Objects.requireNonNull(costShare, "costShare");
    Objects.requireNonNull(prepaymentPaid, "prepaymentPaid");
    Objects.requireNonNull(balance, "balance");
  }
}
