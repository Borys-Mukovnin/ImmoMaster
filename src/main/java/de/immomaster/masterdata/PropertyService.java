package de.immomaster.masterdata;

import java.math.BigDecimal;
import java.time.LocalDate;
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

  /**
   * Heating settings of a property, active or not (E-06), e.g. for the heating cost split.
   *
   * @return the settings, or empty if no property has this ID
   */
  Optional<HeatingSettings> heatingSettings(long propertyId);

  /**
   * Total living area of a property (Gesamtwohnfläche, F-01): the sum of the living areas of all
   * its rental units, whatever their type. Units without a living area count as 0. Whether a unit
   * is rented or blocked doesn't matter.
   *
   * @return the area in m², 0 if the property has no unit with a living area or does not exist
   */
  BigDecimal totalLivingArea(long propertyId);

  /**
   * Like {@link #totalLivingArea(long)}, but only with the units that are rentable on the reference
   * date (rentable from/until, both inclusive). Blocked units count, because they still belong to
   * the building.
   *
   * @return the area in m², 0 if no unit with a living area is rentable on that date
   */
  BigDecimal totalLivingArea(long propertyId, LocalDate referenceDate);
}
