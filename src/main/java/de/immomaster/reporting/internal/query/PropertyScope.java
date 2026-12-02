package de.immomaster.reporting.internal.query;

/** SQL fragment for the property selection shared by the reporting queries. */
final class PropertyScope {

  /**
   * One property if {@code :propertyId} is given (even a deactivated one: the user chose it),
   * otherwise all <em>active</em> properties; a deactivated (e.g. sold) property no longer counts
   * in "all" (F-01). Needs the alias {@code ru} for {@code rental_unit} and {@code :propertyId}
   * bound as BIGINT.
   */
  static final String FILTER =
      "(ru.property_id = :propertyId OR (CAST(:propertyId AS BIGINT) IS NULL"
          + " AND EXISTS (SELECT 1 FROM property p WHERE p.id = ru.property_id AND p.active)))";

  private PropertyScope() {}
}
