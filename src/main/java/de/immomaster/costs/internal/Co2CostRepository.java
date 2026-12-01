package de.immomaster.costs.internal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** CO2 costs (F-35). */
public interface Co2CostRepository extends JpaRepository<Co2Cost, Long> {

  /** The CO2 costs of a property and settlement year (at most one). */
  Optional<Co2Cost> findByPropertyIdAndYear(long propertyId, int year);
}
