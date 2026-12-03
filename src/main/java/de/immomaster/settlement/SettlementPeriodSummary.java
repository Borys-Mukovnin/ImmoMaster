package de.immomaster.settlement;

import de.immomaster.common.DateRange;
import java.time.Instant;
import java.util.Objects;

/**
 * A settlement period (Abrechnungsperiode, F-40) of a property and year.
 *
 * @param id the period
 * @param propertyId the property
 * @param year the settlement year
 * @param period the settlement period P (R-01), a closed range
 * @param status the status (spec 2.3.3)
 * @param releaseNumber how often the period was released (0 = never)
 * @param releasedAt when it was last released, null if never
 * @param releasedBy who last released it, null if never
 * @param version the version for optimistic locking (F-85)
 */
public record SettlementPeriodSummary(
    long id,
    long propertyId,
    int year,
    DateRange period,
    SettlementStatus status,
    int releaseNumber,
    Instant releasedAt,
    String releasedBy,
    long version) {

  /**
   * Validates the summary.
   *
   * @throws NullPointerException if period or status is null
   */
  public SettlementPeriodSummary {
    Objects.requireNonNull(period, "period");
    Objects.requireNonNull(status, "status");
  }
}
