package de.immomaster.lease;

import java.util.List;
import java.util.Objects;

/**
 * A lease with the parts that define who used which unit when, e.g. as settlement input (F-41,
 * F-42, F-45, R-02, R-03).
 *
 * @param lease the lease
 * @param leaseUnits its lease units, ordered by start, then lease unit ID
 * @param conditionPeriods its condition periods, ordered by start
 * @param parties all its parties, past and current, ordered by valid from, then person ID
 */
public record LeaseDetails(
    LeaseSummary lease,
    List<LeaseUnitSummary> leaseUnits,
    List<ConditionPeriodSummary> conditionPeriods,
    List<LeasePartySummary> parties) {

  public LeaseDetails {
    Objects.requireNonNull(lease, "lease");
    leaseUnits = List.copyOf(leaseUnits);
    conditionPeriods = List.copyOf(conditionPeriods);
    parties = List.copyOf(parties);
  }
}
