package de.immomaster.masterdata;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Rental units (Mieteinheiten) and their blocks (F-02): lookups for other modules and the
 * maintenance used by the unit pages and the CSV import (F-83).
 *
 * <p>ADMIN and CLERK write (3.3.1). Every successful write publishes a {@link
 * RentalUnitChangedEvent}.
 */
public interface RentalUnitService {

  /** Upper bound for {@link #searchByCode(String, int)} results. */
  int MAX_SEARCH_RESULTS = 50;

  /**
   * Finds a rental unit by its ID, including its property ID and blocks.
   *
   * @return the unit, or empty if no unit has this ID
   */
  Optional<RentalUnitSummary> findById(long rentalUnitId);

  /**
   * Finds a rental unit by its business key (Kürzel) within a property, ignoring case, e.g. for the
   * CSV import (F-83).
   *
   * @param propertyId the property
   * @param code the code; surrounding spaces are ignored
   * @return the unit, or empty if the property has no unit with this code
   */
  Optional<RentalUnitSummary> findByCode(long propertyId, String code);

  /**
   * Returns a rental unit with all its fields and blocks for editing.
   *
   * @return the unit, or empty if no unit has this ID
   */
  Optional<RentalUnitDetails> findDetails(long rentalUnitId);

  /**
   * Finds several rental units at once, e.g. to check that all units of a lease belong to the same
   * property (BR-02). Unknown IDs are skipped, so callers can compare the result size.
   *
   * @return the found units, ordered by property and code
   */
  List<RentalUnitSummary> findByIds(Collection<Long> rentalUnitIds);

  /**
   * Searches rental units of all properties by code, e.g. for the global search in the header
   * (3.5): case-insensitive substring match.
   *
   * @param query search text; blank returns an empty list
   * @param limit maximum number of results, capped at {@value #MAX_SEARCH_RESULTS}
   * @return the matching units, ordered by code, then property
   */
  List<RentalUnitSummary> searchByCode(String query, int limit);

  /**
   * All rental units of a property, ordered by code as plain text (so "W10" sorts before "W2").
   *
   * @return the units, empty if the property has none or does not exist
   */
  List<RentalUnitSummary> findByProperty(long propertyId);

  /**
   * Creates a rental unit. It stays in its property for good, because all units of a lease must
   * belong to the same property (BR-02).
   *
   * @param propertyId the property
   * @param data the fields, validated with German field messages (BR-01, BR-11)
   * @return the ID of the new unit
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the property does
   *     not exist or already has a unit with this code
   */
  long create(long propertyId, @NotNull @Valid RentalUnitData data);

  /**
   * Changes all fields of a rental unit. Its blocks stay as they are.
   *
   * @param rentalUnitId the unit
   * @param data the new fields, validated as in {@link #create}
   * @param expectedVersion the version the user started from (F-85)
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the unit does not
   *     exist or the property has another unit with this code
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     unit in the meantime
   */
  void update(long rentalUnitId, @NotNull @Valid RentalUnitData data, long expectedVersion);

  /**
   * Deletes a rental unit without dependent data, together with its blocks, also those added since
   * the user loaded the unit. One with leases or consumption values must get a "vermietbar bis"
   * date instead (BR-10).
   *
   * @param rentalUnitId the unit
   * @param expectedVersion the version the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the unit does not
   *     exist or still has dependent data
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     unit in the meantime
   */
  void delete(long rentalUnitId, long expectedVersion);

  /**
   * Blocks a rental unit for a period, e.g. for a renovation. Existing leases are not checked, and
   * blocks may overlap.
   *
   * @param rentalUnitId the unit
   * @param data period and reason, validated with German field messages (BR-11)
   * @return the ID of the new block
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the unit does not
   *     exist
   */
  long addBlock(long rentalUnitId, @NotNull @Valid UnitBlockData data);

  /**
   * Changes period and reason of a block.
   *
   * @param blockId the block
   * @param data the new fields, validated as in {@link #addBlock}
   * @param expectedVersion the version of the block the user started from (F-85)
   * @throws jakarta.validation.ConstraintViolationException if a field is invalid
   * @throws de.immomaster.common.error.BusinessException with a German message if the block does
   *     not exist
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     block in the meantime
   */
  void updateBlock(long blockId, @NotNull @Valid UnitBlockData data, long expectedVersion);

  /**
   * Removes a block, so the unit can be rented again in that period. To end it early, change its
   * last day with {@link #updateBlock} instead.
   *
   * @param blockId the block
   * @param expectedVersion the version of the block the user started from (F-85)
   * @throws de.immomaster.common.error.BusinessException with a German message if the block does
   *     not exist
   * @throws org.springframework.dao.OptimisticLockingFailureException if someone else changed the
   *     block in the meantime
   */
  void removeBlock(long blockId, long expectedVersion);
}
