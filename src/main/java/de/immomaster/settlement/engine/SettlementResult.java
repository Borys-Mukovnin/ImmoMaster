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
 * <p>Units are asked for per allocation key: its method and, for WVZ, its code (several keys may
 * use the WVZ method). A party is a lease; its units include all its lease units (e.g. apartment
 * and garage).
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
   * Total units G_k of an allocation key: sum over all segments, parties and vacancy (R-05).
   *
   * @param method the key's allocation method
   * @param keyCode the key's code (needed for WVZ, ignored otherwise)
   * @return the unrounded total
   * @throws IllegalArgumentException for FEST (not defined by R-03), for AGT without a degree-day
   *     table covering the period, and for WVZ without key code
   */
  public BigDecimal totalUnits(AllocationMethod method, String keyCode) {
    return sumUnits(method, keyCode, s -> true);
  }

  /**
   * Total units of a key whose method is not WVZ (convenience for {@link #totalUnits(
   * AllocationMethod, String)}).
   *
   * @param method the allocation method, not WVZ
   * @return the unrounded total
   */
  public BigDecimal totalUnits(AllocationMethod method) {
    return totalUnits(method, null);
  }

  /**
   * The key units E of one party for an allocation key: sum over its segments (R-06).
   *
   * @param leaseId the lease
   * @param method the key's allocation method
   * @param keyCode the key's code (needed for WVZ, ignored otherwise)
   * @return the unrounded units, 0 if the lease has no segment
   * @throws IllegalArgumentException as {@link #totalUnits(AllocationMethod, String)}
   */
  public BigDecimal unitsOf(long leaseId, AllocationMethod method, String keyCode) {
    return sumUnits(method, keyCode, isLease(leaseId));
  }

  /**
   * The key units of one party for a key whose method is not WVZ.
   *
   * @param leaseId the lease
   * @param method the allocation method, not WVZ
   * @return the unrounded units
   */
  public BigDecimal unitsOf(long leaseId, AllocationMethod method) {
    return unitsOf(leaseId, method, null);
  }

  /**
   * The key units of the vacancy for an allocation key (landlord's part).
   *
   * @param method the key's allocation method
   * @param keyCode the key's code (needed for WVZ, ignored otherwise)
   * @return the unrounded units
   * @throws IllegalArgumentException as {@link #totalUnits(AllocationMethod, String)}
   */
  public BigDecimal vacancyUnits(AllocationMethod method, String keyCode) {
    return sumUnits(method, keyCode, UsageSegment::isVacancy);
  }

  /**
   * The key units of the vacancy for a key whose method is not WVZ.
   *
   * @param method the allocation method, not WVZ
   * @return the unrounded units
   */
  public BigDecimal vacancyUnits(AllocationMethod method) {
    return vacancyUnits(method, null);
  }

  private BigDecimal sumUnits(
      AllocationMethod method, String keyCode, Predicate<UsageSegment> filter) {
    requireDefined(method, keyCode);
    return keyUnits.stream()
        .filter(k -> filter.test(k.segment()))
        .map(k -> k.unitsOf(method, keyCode))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private void requireDefined(AllocationMethod method, String keyCode) {
    Objects.requireNonNull(method, "method");
    if (method == AllocationMethod.FEST) {
      throw new IllegalArgumentException(
          "allocation method FEST has no key units (not defined in R-03)");
    }
    if (method == AllocationMethod.WVZ && keyCode == null) {
      throw new IllegalArgumentException("WVZ units need the allocation key code");
    }
    if (method == AllocationMethod.AGT
        && !segments.isEmpty()
        && keyUnits.stream().noneMatch(k -> k.units().containsKey(AllocationMethod.AGT))) {
      throw new IllegalArgumentException(
          "AGT needs a degree-day table valid for every year of the period");
    }
  }

  private static Predicate<UsageSegment> isLease(long leaseId) {
    return s -> s.leaseId() != null && s.leaseId() == leaseId;
  }
}
