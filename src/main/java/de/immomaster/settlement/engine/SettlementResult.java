package de.immomaster.settlement.engine;

import de.immomaster.costs.AllocationMethod;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Result of the settlement engine. So far it holds the usage segments (R-02) and their key units
 * (R-03, R-05); shares and balances are added by the following engine steps.
 *
 * @param periodDays Tage_P of the settlement period (R-01)
 * @param segments all usage and vacancy segments, ordered by rental unit, start date, lease
 * @param keyUnits the key units of each segment, in the same order as {@code segments}
 */
public record SettlementResult(
    long periodDays, List<UsageSegment> segments, List<SegmentKeyUnits> keyUnits) {

  /**
   * Copies the lists.
   *
   * @throws IllegalArgumentException if the key units do not belong to the segments
   */
  public SettlementResult {
    segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
    keyUnits = List.copyOf(Objects.requireNonNull(keyUnits, "keyUnits"));
    if (!keyUnits.stream().map(SegmentKeyUnits::segment).toList().equals(segments)) {
      throw new IllegalArgumentException("key units must be given for every segment, in order");
    }
  }

  /**
   * Returns the usage segments of one lease (party).
   *
   * @param leaseId the lease
   * @return its segments in result order
   */
  public List<UsageSegment> segmentsOf(long leaseId) {
    return segments.stream().filter(isLease(leaseId)).toList();
  }

  /**
   * Returns the usage days of a party (Nutzungstage, e.g. "Ihr Anteil in x von 365 Tagen"): the
   * number of distinct days on which the lease used at least one unit. A lease with an apartment
   * and a garage therefore counts each day once.
   *
   * @param leaseId the lease
   * @return the days, 0 if the lease has no segment
   */
  public long usageDays(long leaseId) {
    return segmentsOf(leaseId).stream()
        .flatMap(s -> s.range().start().datesUntil(s.range().end().plusDays(1)))
        .distinct()
        .count();
  }

  /**
   * Returns the vacancy segments.
   *
   * @return the segments without lease
   */
  public List<UsageSegment> vacancySegments() {
    return segments.stream().filter(UsageSegment::isVacancy).toList();
  }

  /**
   * Total units G_k of an allocation method: sum over all segments, parties and vacancy (R-05).
   *
   * @param method the allocation method
   * @return the unrounded total
   * @throws IllegalArgumentException for FEST (not defined by R-03) and for AGT without a
   *     degree-day table in the input
   */
  public BigDecimal totalUnits(AllocationMethod method) {
    return sumUnits(method, s -> true);
  }

  /**
   * The key units E of one party for an allocation method: sum over its segments (R-06).
   *
   * @param leaseId the lease
   * @param method the allocation method
   * @return the unrounded units, 0 if the lease has no segment
   * @throws IllegalArgumentException as {@link #totalUnits}
   */
  public BigDecimal unitsOf(long leaseId, AllocationMethod method) {
    return sumUnits(method, isLease(leaseId));
  }

  /**
   * The key units of the vacancy for an allocation method (landlord's part).
   *
   * @param method the allocation method
   * @return the unrounded units
   * @throws IllegalArgumentException as {@link #totalUnits}
   */
  public BigDecimal vacancyUnits(AllocationMethod method) {
    return sumUnits(method, UsageSegment::isVacancy);
  }

  private BigDecimal sumUnits(AllocationMethod method, Predicate<UsageSegment> filter) {
    requireDefined(method);
    return keyUnits.stream()
        .filter(k -> filter.test(k.segment()))
        .map(k -> k.unitsOf(method))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private void requireDefined(AllocationMethod method) {
    Objects.requireNonNull(method, "method");
    if (method == AllocationMethod.FEST) {
      throw new IllegalArgumentException(
          "allocation method FEST has no key units (not defined in R-03)");
    }
    if (method == AllocationMethod.AGT
        && !segments.isEmpty()
        && keyUnits.stream().noneMatch(k -> k.units().containsKey(AllocationMethod.AGT))) {
      throw new IllegalArgumentException("AGT needs a degree-day table in the engine input");
    }
  }

  private static Predicate<UsageSegment> isLease(long leaseId) {
    return s -> s.leaseId() != null && s.leaseId() == leaseId;
  }
}
