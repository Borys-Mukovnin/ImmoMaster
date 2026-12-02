package de.immomaster.costs.internal;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** Cost items (F-31). */
public interface CostItemRepository extends JpaRepository<CostItem, Long> {

  /** The items of a property and settlement year, with cost type and allocation key loaded. */
  @EntityGraph(attributePaths = {"costType", "allocationKey"})
  List<CostItem> findByPropertyIdAndYearOrderByNameAsc(long propertyId, int year);
}
