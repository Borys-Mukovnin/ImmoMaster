package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.ledger.PrepaymentSummary;
import java.util.List;
import java.util.Objects;

/**
 * The settlement of one party (Einzelabrechnung): cost share, prepayments and balance (R-11, R-12,
 * R-15, E-02, F-43).
 *
 * @param leaseId the lease (party)
 * @param usagePeriod first to last day the lease used a unit in the period; null if it has no usage
 *     (prepayments only). With a gap in the usage (moved out and back in) the range is longer than
 *     {@code usageDays}; the letter shows the usage days.
 * @param usageDays distinct days with usage (Nutzungstage), 0 without usage
 * @param lines its share in every cost line it has units in, in the allocation's line order
 * @param costShareUnrounded Σ of its unrounded shares
 * @param costShare the cost share: the unrounded sum rounded HALF_UP to cents (R-12)
 * @param roundingDifference cost share − Σ line shares each rounded to cents; shown in the letter
 *     so the rounded lines still add up to the cost share (R-12)
 * @param prepayments its prepayments per type from the ledger (F-43)
 * @param prepaymentsPaid VZ_IST: Σ paid, credited in the settlement (E-02)
 * @param prepaymentsDue VZ_SOLL: Σ due, informative only (E-02)
 * @param balance VZ_IST − cost share (R-11): &gt; 0 credit, &lt; 0 amount due, 0 settled
 * @param effectiveMonthlyPrepayment cost share (the rounded one, R-12) / usage days × Tage_P / 12
 *     (R-15), the result unrounded; 0 without usage
 */
public record PartySettlementResult(
    long leaseId,
    DateRange usagePeriod,
    long usageDays,
    List<PartyCostLine> lines,
    Money costShareUnrounded,
    Money costShare,
    Money roundingDifference,
    List<PrepaymentSummary> prepayments,
    Money prepaymentsPaid,
    Money prepaymentsDue,
    Money balance,
    Money effectiveMonthlyPrepayment) {

  /** Checks for nulls and copies the lists. */
  public PartySettlementResult {
    lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
    Objects.requireNonNull(costShareUnrounded, "costShareUnrounded");
    Objects.requireNonNull(costShare, "costShare");
    Objects.requireNonNull(roundingDifference, "roundingDifference");
    prepayments = List.copyOf(Objects.requireNonNull(prepayments, "prepayments"));
    Objects.requireNonNull(prepaymentsPaid, "prepaymentsPaid");
    Objects.requireNonNull(prepaymentsDue, "prepaymentsDue");
    Objects.requireNonNull(balance, "balance");
    Objects.requireNonNull(effectiveMonthlyPrepayment, "effectiveMonthlyPrepayment");
  }

  /**
   * Returns whether the party gets money back (Guthaben).
   *
   * @return true if the balance is &gt; 0
   */
  public boolean isCredit() {
    return balance.isPositive();
  }

  /**
   * Returns whether the party has to pay (Nachzahlung).
   *
   * @return true if the balance is &lt; 0
   */
  public boolean isAmountDue() {
    return balance.isNegative();
  }

  /**
   * VZ_IST − VZ_SOLL, shown informatively (E-02); negative if prepayments are still open.
   *
   * @return the difference, never positive because {@link PrepaymentSummary} keeps paid ≤ due
   */
  public Money prepaymentsDifference() {
    return prepaymentsPaid.minus(prepaymentsDue);
  }
}
