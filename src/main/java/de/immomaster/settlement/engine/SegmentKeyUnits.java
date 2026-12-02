package de.immomaster.settlement.engine;

import de.immomaster.costs.AllocationMethod;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * The key units (Schlüsseleinheiten, R-03) of one usage or vacancy segment, per allocation method.
 * Values are unrounded (R-12). FEST has no units because R-03 does not define it.
 *
 * @param segment the segment
 * @param units the units per allocation method; AGT is missing if no degree-day table was given
 */
public record SegmentKeyUnits(UsageSegment segment, Map<AllocationMethod, BigDecimal> units) {

  /** Copies the map. */
  public SegmentKeyUnits {
    Objects.requireNonNull(segment, "segment");
    units = Map.copyOf(new EnumMap<>(Objects.requireNonNull(units, "units")));
  }

  /**
   * Returns the units of one allocation method.
   *
   * @param method the method
   * @return the units, 0 if the method has no units for this segment
   */
  public BigDecimal unitsOf(AllocationMethod method) {
    return units.getOrDefault(method, BigDecimal.ZERO);
  }
}
