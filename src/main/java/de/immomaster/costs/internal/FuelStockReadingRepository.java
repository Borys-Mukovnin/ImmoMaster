package de.immomaster.costs.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Fuel stock readings (F-33). */
public interface FuelStockReadingRepository extends JpaRepository<FuelStockReading, Long> {

  /** The reading of a property at exactly this date (one per date). */
  Optional<FuelStockReading> findByPropertyIdAndReadingDate(long propertyId, LocalDate date);

  /** The latest reading on or before a date, e.g. the opening stock of a year (R-08). */
  Optional<FuelStockReading> findFirstByPropertyIdAndReadingDateLessThanEqualOrderByReadingDateDesc(
      long propertyId, LocalDate date);

  /** All readings of a property, oldest first. */
  List<FuelStockReading> findByPropertyIdOrderByReadingDateAsc(long propertyId);
}
