package de.immomaster.masterdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Read-only view of a rental unit (Mieteinheit, F-02) for other modules, including its blocks.
 *
 * @param livingArea living area in m²; required for apartments, may be {@code null} for other types
 * @param rentableFrom first rentable day, {@code null} = no restriction
 * @param rentableUntil last rentable day (inclusive), {@code null} = no restriction
 * @param blocks blocks ordered by start date
 */
public record RentalUnitSummary(
    Long id,
    Long propertyId,
    String code,
    UnitType unitType,
    String location,
    BigDecimal livingArea,
    LocalDate rentableFrom,
    LocalDate rentableUntil,
    List<UnitBlockSummary> blocks) {

  public RentalUnitSummary {
    blocks = List.copyOf(blocks);
  }

  /** Whether the day lies within rentable from/until (F-02). Blocks are not considered. */
  public boolean isRentableOn(LocalDate date) {
    return (rentableFrom == null || !date.isBefore(rentableFrom))
        && (rentableUntil == null || !date.isAfter(rentableUntil));
  }

  /** Whether a block applies on the given day (F-02, status BLOCKED in F-03). */
  public boolean isBlockedOn(LocalDate date) {
    return blocks.stream().anyMatch(block -> block.covers(date));
  }
}
