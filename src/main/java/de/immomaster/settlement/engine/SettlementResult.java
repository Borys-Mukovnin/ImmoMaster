package de.immomaster.settlement.engine;

import java.util.List;
import java.util.Objects;

/**
 * Result of the settlement engine. So far it holds the usage segments (R-02); key units, shares and
 * balances are added by the following engine steps.
 *
 * @param periodDays Tage_P of the settlement period (R-01)
 * @param segments all usage and vacancy segments, ordered by rental unit, start date, lease
 */
public record SettlementResult(long periodDays, List<UsageSegment> segments) {

  /** Copies the list. */
  public SettlementResult {
    segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
  }

  /**
   * Returns the usage segments of one lease (party).
   *
   * @param leaseId the lease
   * @return its segments in result order
   */
  public List<UsageSegment> segmentsOf(long leaseId) {
    return segments.stream().filter(s -> s.leaseId() != null && s.leaseId() == leaseId).toList();
  }

  /**
   * Returns the vacancy segments.
   *
   * @return the segments without lease
   */
  public List<UsageSegment> vacancySegments() {
    return segments.stream().filter(UsageSegment::isVacancy).toList();
  }
}
