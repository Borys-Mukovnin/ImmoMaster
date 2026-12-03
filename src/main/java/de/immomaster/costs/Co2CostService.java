package de.immomaster.costs;

import de.immomaster.common.Money;
import java.math.BigDecimal;
import java.util.Optional;

/**
 * Records the CO2 costs of a property and settlement year (F-35). Their split into landlord and
 * tenant share (R-09) is read through {@link CostService#co2CostSplit}.
 */
public interface Co2CostService {

  /**
   * Returns the recorded CO2 costs.
   *
   * @param propertyId the property
   * @param year the settlement year
   * @return the record, or empty if none was recorded
   */
  Optional<Co2CostDetails> find(long propertyId, int year);

  /**
   * Records the CO2 costs of a year, or replaces the values recorded before (one record per
   * property and year).
   *
   * @param propertyId the property
   * @param year the settlement year
   * @param amount the CO2 costs in whole cents, ≥ 0 (BR-09)
   * @param emissionsKg the CO2 emissions in kg, ≥ 0, at most 3 decimal places
   * @param expectedVersion the version read before a change; null when recording the first time
   * @return the ID of the record
   * @throws de.immomaster.common.period.SettlementPeriodLockedException if the year lies in a
   *     released settlement period (BR-08)
   * @throws de.immomaster.common.error.BusinessException if a value is invalid, or a record exists
   *     but no version was given
   * @throws org.springframework.dao.OptimisticLockingFailureException if the record was changed
   *     meanwhile (F-85)
   */
  long record(
      long propertyId, int year, Money amount, BigDecimal emissionsKg, Long expectedVersion);
}
