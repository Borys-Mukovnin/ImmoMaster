package de.immomaster.costs.internal;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Fuel deliveries (F-33). */
public interface FuelDeliveryRepository extends JpaRepository<FuelDelivery, Long> {

  /** Deliveries of a property between two dates (both inclusive), oldest first (FIFO, R-08). */
  List<FuelDelivery> findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
      long propertyId, LocalDate from, LocalDate to);

  /** The latest delivery before a date. */
  Optional<FuelDelivery> findFirstByPropertyIdAndDeliveryDateBeforeOrderByDeliveryDateDescIdDesc(
      long propertyId, LocalDate date);

  /** The earliest delivery after a date. */
  Optional<FuelDelivery> findFirstByPropertyIdAndDeliveryDateAfterOrderByDeliveryDateAscIdAsc(
      long propertyId, LocalDate date);

  /** Waits for other transactions with the same keys; released at the end of the transaction. */
  @Query(value = "SELECT 1 FROM pg_advisory_xact_lock(:namespace, :key)", nativeQuery = true)
  int lock(int namespace, int key);
}
