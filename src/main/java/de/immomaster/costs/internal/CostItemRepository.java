package de.immomaster.costs.internal;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Cost items (F-31). */
public interface CostItemRepository extends JpaRepository<CostItem, Long> {

  /** The items of a property and settlement year, with cost type and allocation key loaded. */
  @EntityGraph(attributePaths = {"costType", "allocationKey"})
  List<CostItem> findByPropertyIdAndYearOrderByNameAsc(long propertyId, int year);

  /**
   * The (property, settlement year) pairs that have cost items of a cost type, e.g. to lock and
   * notify when the type's flags change.
   */
  @Query(
      "select distinct new de.immomaster.costs.internal.PropertyYear(c.propertyId, c.year)"
          + " from CostItem c where c.costType.id = :costTypeId")
  List<PropertyYear> findPropertyYearsUsing(@Param("costTypeId") long costTypeId);
}
