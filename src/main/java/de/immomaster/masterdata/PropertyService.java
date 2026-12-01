package de.immomaster.masterdata;

import java.util.List;
import java.util.Optional;

/** Read access to properties (F-01) for other modules. */
public interface PropertyService {

  /**
   * Finds a property by its ID, active or not.
   *
   * @return the property, or empty if no property has this ID
   */
  Optional<PropertySummary> findById(long propertyId);

  /** All properties including deactivated ones, ordered by name. */
  List<PropertySummary> findAll();

  /** Active properties only, ordered by name, e.g. for the selection when creating a lease. */
  List<PropertySummary> findActive();
}
