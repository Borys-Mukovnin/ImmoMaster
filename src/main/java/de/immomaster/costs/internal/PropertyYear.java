package de.immomaster.costs.internal;

/**
 * A property and settlement year, e.g. the scope of a cost data change.
 *
 * @param propertyId the property
 * @param year the settlement year
 */
public record PropertyYear(long propertyId, int year) {

  /**
   * Constructor for JPQL projections, where the year arrives as its wrapper type.
   *
   * @param propertyId the property
   * @param year the settlement year
   */
  public PropertyYear(Long propertyId, Integer year) {
    this(propertyId.longValue(), year.intValue());
  }
}
