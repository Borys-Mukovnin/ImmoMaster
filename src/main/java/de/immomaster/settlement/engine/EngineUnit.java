package de.immomaster.settlement.engine;

import de.immomaster.common.DateRange;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.util.Objects;

/**
 * A rental unit as engine input.
 *
 * @param rentalUnitId the rental unit
 * @param unitType the unit type; only apartments count for AWE (R-03)
 * @param livingArea living area in m², ≥ 0 (0 for e.g. a parking space)
 * @param availability days the unit exists and can be rented (rentable from/until); null means the
 *     whole settlement period. Vacancy is only counted inside it.
 */
public record EngineUnit(
    long rentalUnitId, UnitType unitType, BigDecimal livingArea, DateRange availability) {

  /**
   * Validates the unit.
   *
   * @throws IllegalArgumentException if the living area is negative
   */
  public EngineUnit {
    Objects.requireNonNull(unitType, "unitType");
    Objects.requireNonNull(livingArea, "livingArea");
    if (livingArea.signum() < 0) {
      throw new IllegalArgumentException("living area must not be negative: " + livingArea);
    }
  }

  /**
   * Creates a unit that is available during the whole settlement period.
   *
   * @param rentalUnitId the rental unit
   * @param unitType the unit type
   * @param livingArea living area in m²
   * @return the unit
   */
  public static EngineUnit of(long rentalUnitId, UnitType unitType, BigDecimal livingArea) {
    return new EngineUnit(rentalUnitId, unitType, livingArea, null);
  }
}
