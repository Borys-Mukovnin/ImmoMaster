package de.immomaster.reporting.internal.query;

/** SQL fragment for the property selection shared by the reporting queries. */
final class PropertyScope {

  /**
   * One property if {@code :propertyId} is given (even a deactivated one: the user chose it),
   * otherwise all <em>active</em> properties; a deactivated (e.g. sold) property no longer counts
   * in "all" (F-01). Needs the alias {@code ru} for {@code rental_unit} and {@code :propertyId}
   * bound as BIGINT.
   */
  static final String FILTER = filterOn("ru.property_id");

  private PropertyScope() {}

  /** The same selection as {@link #FILTER} for any column that holds a property ID. */
  static String filterOn(String propertyColumn) {
    return "("
        + propertyColumn
        + " = :propertyId OR (CAST(:propertyId AS BIGINT) IS NULL"
        + " AND EXISTS (SELECT 1 FROM property p WHERE p.id = "
        + propertyColumn
        + " AND p.active)))";
  }
}
