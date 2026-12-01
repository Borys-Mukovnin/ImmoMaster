package de.immomaster.costs.internal;

import java.util.List;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consumption readings (F-36). */
public interface ConsumptionReadingRepository extends JpaRepository<ConsumptionReading, Long> {

  /** The readings of a property and settlement year, with the allocation key loaded. */
  @EntityGraph(attributePaths = "allocationKey")
  List<ConsumptionReading> findByPropertyIdAndYearOrderByRentalUnitIdAsc(long propertyId, int year);
}
