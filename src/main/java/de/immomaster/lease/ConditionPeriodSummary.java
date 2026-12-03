package de.immomaster.lease;

import de.immomaster.common.DateRange;
import java.util.Objects;

/**
 * Read-only view of a condition period (Konditionsperiode, F-11) with the persons in the household,
 * e.g. for the person-based keys of the settlement (R-03).
 *
 * @param conditionPeriodId the condition period
 * @param leaseId the lease
 * @param valid the days the conditions apply: the period's validity within the lease term, not cut
 *     to any requested period; may be open-ended
 * @param householdSize persons in the household, ≥ 0
 */
public record ConditionPeriodSummary(
    long conditionPeriodId, long leaseId, DateRange valid, int householdSize) {

  public ConditionPeriodSummary {
    Objects.requireNonNull(valid, "valid");
  }
}
