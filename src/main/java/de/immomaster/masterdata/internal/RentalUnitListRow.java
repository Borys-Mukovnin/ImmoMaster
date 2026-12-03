package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of the list of rental units across properties (F-02, 3.5). Occupancy and status are not
 * part of it; they belong to the occupancy overview (F-03).
 *
 * @param livingArea in m², {@code null} if not recorded
 * @param rentableFrom first rentable day, {@code null} = no restriction
 * @param rentableUntil last rentable day, {@code null} = no restriction
 */
public record RentalUnitListRow(
    long id,
    long propertyId,
    String propertyName,
    String code,
    UnitType unitType,
    String location,
    BigDecimal livingArea,
    LocalDate rentableFrom,
    LocalDate rentableUntil) {}
