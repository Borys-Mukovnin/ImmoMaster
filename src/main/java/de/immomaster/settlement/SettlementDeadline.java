package de.immomaster.settlement;

import java.time.LocalDate;
import java.util.Objects;

/**
 * The statutory settlement deadline (§ 556 Abs. 3 BGB, E-21, F-47) of a property and year whose
 * settlement is not released yet.
 *
 * @param propertyId the property
 * @param year the settlement year
 * @param periodId the settlement period, or null if it has not been created yet
 * @param status the status of the period, or null if it has not been created yet
 * @param deadline the last day on which the settlement may reach the tenants: end of the settlement
 *     period plus {@code settlement.deadline-months}
 * @param warning true from {@code settlement.deadline-warning-months} before the deadline on,
 *     including after it has passed
 * @param expired true if the reference date is after the deadline
 */
public record SettlementDeadline(
    long propertyId,
    int year,
    Long periodId,
    SettlementStatus status,
    LocalDate deadline,
    boolean warning,
    boolean expired) {

  /**
   * Validates the entry.
   *
   * @throws NullPointerException if deadline is null
   */
  public SettlementDeadline {
    Objects.requireNonNull(deadline, "deadline");
  }

  /**
   * Returns whether the settlement period exists.
   *
   * @return false if the period still has to be created
   */
  public boolean periodCreated() {
    return periodId != null;
  }
}
