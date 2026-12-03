package de.immomaster.masterdata.internal;

import java.math.BigDecimal;

/**
 * Number of rental units and the sum of their living areas of one property, for the property list
 * (F-01). Public only so the query can create it.
 *
 * @param livingArea {@code null} if no unit of the property has a living area
 */
public record UnitStatistics(Long propertyId, long units, BigDecimal livingArea) {

  /** A property without units. */
  static final UnitStatistics NONE = new UnitStatistics(null, 0, null);

  BigDecimal livingAreaOrZero() {
    return livingArea == null ? BigDecimal.ZERO : livingArea;
  }
}
