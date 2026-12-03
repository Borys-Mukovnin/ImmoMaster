package de.immomaster.lease;

import java.time.LocalDate;
import java.util.List;

/**
 * An existing lease brought in by the CSV import (F-83, {@code vertraege.csv} and {@code
 * konditionen.csv}): unlike a new lease (F-10) it has its own lease number and the whole history of
 * condition periods.
 *
 * @param leaseNumber the lease number from the file, kept as it is
 * @param leaseType the lease type
 * @param startDate the lease start
 * @param endDate the lease end, null for an indefinite lease
 * @param noticePeriodMonths the notice period in months, null for the default of 3
 * @param parties the parties, holding for the whole term
 * @param leaseUnits the rental units with their share for the whole term; the additional rent is
 *     given per condition period, so {@link LeaseUnitData#additionalRent()} must be null
 * @param conditionPeriods the condition periods; the first starts with the lease (BR-04)
 */
public record LeaseImportData(
    String leaseNumber,
    LeaseType leaseType,
    LocalDate startDate,
    LocalDate endDate,
    Integer noticePeriodMonths,
    List<LeasePartyData> parties,
    List<LeaseUnitData> leaseUnits,
    List<ConditionPeriodData> conditionPeriods) {

  /** Copies the lists. */
  public LeaseImportData {
    parties = parties == null ? List.of() : List.copyOf(parties);
    leaseUnits = leaseUnits == null ? List.of() : List.copyOf(leaseUnits);
    conditionPeriods = conditionPeriods == null ? List.of() : List.copyOf(conditionPeriods);
  }
}
