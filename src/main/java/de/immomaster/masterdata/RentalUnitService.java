package de.immomaster.masterdata;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Read access to rental units and their blocks (F-02) for other modules. */
public interface RentalUnitService {

  /**
   * Finds a rental unit by its ID, including its property ID and blocks.
   *
   * @return the unit, or empty if no unit has this ID
   */
  Optional<RentalUnitSummary> findById(long rentalUnitId);

  /**
   * Finds several rental units at once, e.g. to check that all units of a lease belong to the same
   * property (BR-02). Unknown IDs are skipped, so callers can compare the result size.
   *
   * @return the found units, ordered by property and code
   */
  List<RentalUnitSummary> findByIds(Collection<Long> rentalUnitIds);

  /**
   * All rental units of a property, ordered by code as plain text (so "W10" sorts before "W2").
   *
   * @return the units, empty if the property has none or does not exist
   */
  List<RentalUnitSummary> findByProperty(long propertyId);
}
