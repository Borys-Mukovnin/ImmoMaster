package de.immomaster.masterdata;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Properties (Liegenschaften, F-01): lookups for other modules and the maintenance used by the
 * property pages and the CSV import (F-83).
 *
 * <p>ADMIN and CLERK write (3.3.1). Every successful write publishes a {@link
 * PropertyChangedEvent}.
 */
public interface PropertyService {

  /**
   * Finds a property by its ID, active or not.
   *
   * @return the property, or empty if no property has this ID
   */
  Optional<PropertySummary> findById(long propertyId);

  /**
   * Finds a property by its business key (Liegenschaftskürzel), ignoring case, active or not.
   *
   * @param code the code; surrounding spaces are ignored
   * @return the property, or empty if no property has this code
   */
  Optional<PropertySummary> findByCode(String code);

  /**
   * Returns a property with all its fields for editing, active or not. The IBAN is in clear text
   * only if the current user is ADMIN or CLERK; everyone else gets it masked (3.3.1).
   *
   * @return the property, or empty if no property has this ID
   */
  Optional<PropertyDetails> findDetails(long propertyId);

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

  /**
   * Creates an active property.
   *
   * @param data the fields, validated with German field messages (BR-06, BR-07, BR-11)
   * @return the ID of the new property
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the code is taken
   */
  long create(@NotNull @Valid PropertyData data);

  /**
   * Changes all fields of a property.
   *
   * @param propertyId the property
   * @param data the new fields, validated as in {@link #create}
   * @param expectedVersion the version the user started from (F-85)
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist or the code is taken
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     property in the meantime
   */
  void update(long propertyId, @NotNull @Valid PropertyData data, long expectedVersion);

  /**
   * Deactivates or reactivates a property. A deactivated property keeps its data but is no longer
   * offered for new leases ({@link #findActive}). Nothing happens if it already has that state.
   *
   * @param propertyId the property
   * @param active {@code false} to deactivate, {@code true} to reactivate
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     property in the meantime
   */
  void setActive(long propertyId, boolean active, long expectedVersion);

  /**
   * Deletes a property without dependent data. One with rental units, costs or settlement periods
   * must be deactivated instead (BR-10).
   *
   * @param propertyId the property
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist or still has dependent data
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     property in the meantime
   */
  void delete(long propertyId, long expectedVersion);
}
