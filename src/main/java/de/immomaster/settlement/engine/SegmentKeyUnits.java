package de.immomaster.settlement.engine;

import de.immomaster.costs.AllocationMethod;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * The key units (Schlüsseleinheiten, R-03) of one usage or vacancy segment. Values are unrounded
 * (R-12).
 *
 * @param segment the segment
 * @param units the units per allocation method except WVZ; AGT is missing if no degree-day table
 *     covers the period, FEST is never present (not defined by R-03)
 * @param consumption the WVZ units per allocation key code (several keys may use the WVZ method)
 */
public record SegmentKeyUnits(
    UsageSegment segment,
    Map<AllocationMethod, BigDecimal> units,
    Map<String, BigDecimal> consumption) {

  /**
   * Copies the maps.
   *
   * @throws IllegalArgumentException if {@code units} contains WVZ (use {@code consumption})
   */
  public SegmentKeyUnits {
    Objects.requireNonNull(segment, "segment");
    units = Map.copyOf(new EnumMap<>(Objects.requireNonNull(units, "units")));
    consumption = Map.copyOf(Objects.requireNonNull(consumption, "consumption"));
    if (units.containsKey(AllocationMethod.WVZ)) {
      throw new IllegalArgumentException("WVZ units are kept per key code in consumption");
    }
  }

  /**
   * Returns the units of an allocation key.
   *
   * @param method the key's allocation method
   * @param keyCode the key's code; only used for WVZ
   * @return the units; 0 for a WVZ key without recorded value for this segment. For a method
   *     without units here (FEST, or AGT without degree-day table) it also returns 0 — {@link
   *     SettlementResult} rejects those methods before asking a segment.
   */
  public BigDecimal unitsOf(AllocationMethod method, String keyCode) {
    if (method == AllocationMethod.WVZ) {
      return consumption.getOrDefault(Objects.requireNonNull(keyCode, "keyCode"), BigDecimal.ZERO);
    }
    return units.getOrDefault(method, BigDecimal.ZERO);
  }
}
