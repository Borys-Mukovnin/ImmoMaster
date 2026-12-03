package de.immomaster.costs.internal;

import java.util.List;
import java.util.Optional;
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
   * Whether the year has another item with this cost type and name (F-31). Compares with {@code
   * lower()}, the same rule as the unique index {@code uq_cost_item_identity}.
   *
   * @param exceptId an item to ignore, e.g. the one being changed; -1 for none
   */
  @Query(
      "select count(c) > 0 from CostItem c where c.propertyId = :propertyId and c.year = :year"
          + " and c.costType.id = :costTypeId and lower(c.name) = lower(:name)"
          + " and c.id <> :exceptId")
  boolean existsIdentity(
      @Param("propertyId") long propertyId,
      @Param("year") int year,
      @Param("costTypeId") long costTypeId,
      @Param("name") String name,
      @Param("exceptId") long exceptId);

  /**
   * The item of a property and year with this cost type and name, ignoring case (F-31 identity),
   * e.g. the item an invoice of another settlement year belongs to (E-09).
   */
  @Query(
      "select c from CostItem c where c.propertyId = :propertyId and c.year = :year"
          + " and c.costType.id = :costTypeId and lower(c.name) = lower(:name)")
  Optional<CostItem> findIdentity(
      @Param("propertyId") long propertyId,
      @Param("year") int year,
      @Param("costTypeId") long costTypeId,
      @Param("name") String name);

  /**
   * The (property, settlement year) pairs that have cost items of a cost type, e.g. to lock and
   * notify when the type's flags change.
   */
  @Query(
      "select distinct new de.immomaster.costs.internal.PropertyYear(c.propertyId, c.year)"
          + " from CostItem c where c.costType.id = :costTypeId")
  List<PropertyYear> findPropertyYearsUsing(@Param("costTypeId") long costTypeId);
}
