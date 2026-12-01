package de.immomaster.reporting;

import de.immomaster.common.Money;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * Key figures of the dashboard at a reference date (F-60), for one property or all properties.
 * Amounts are exact; rates and averages keep the intermediate scale of R-12 and are rounded only
 * for display.
 *
 * @param propertyId the property, {@code null} = all properties
 * @param activeLeases leases (not drafts) running on the reference date with a unit in the scope
 * @param persons distinct persons who are parties of those leases on the reference date
 * @param totalArea living area of all units in stock (rentable on the reference date), m²
 * @param rentedArea living area occupied on the reference date (area × occupied share), m²
 * @param vacancyRateByArea (total − rented) / total area, between 0 and 1 (E-10, derived); 0 if
 *     there is no living area
 * @param unitCount units in stock (rentable on the reference date); blocked units are included and
 *     count as vacant
 * @param vacantUnitCount units in stock without any occupancy on the reference date
 * @param vacancyRateByUnits vacant share of the units in stock, between 0 and 1
 * @param rentedUnitsByType occupied units per type, e.g. for "+ 6 Stellplätze, 2 Garagen"
 * @param baseRent monthly base rent (Kaltmiete) of the active leases
 * @param additionalRent monthly additional rent (Zusatzmiete)
 * @param prepayments monthly prepayments of all three types
 * @param grossRent monthly gross rent (Warmmiete) = base + additional rent + prepayments
 * @param averageBaseRentPerSquareMetre base rent of residential leases / their rented living area;
 *     {@code null} if no living area is rented
 * @param baseRentProjection base rent × 12 (Hochrechnung)
 * @param yearlyBaseRentDue base rent due in the calendar year of the reference date, pro rata by
 *     day for partial months (R-10), with all condition periods of that year
 */
public record DashboardFigures(
    Long propertyId,
    LocalDate referenceDate,
    int activeLeases,
    int persons,
    BigDecimal totalArea,
    BigDecimal rentedArea,
    BigDecimal vacancyRateByArea,
    int unitCount,
    int vacantUnitCount,
    BigDecimal vacancyRateByUnits,
    Map<UnitType, Integer> rentedUnitsByType,
    Money baseRent,
    Money additionalRent,
    Money prepayments,
    Money grossRent,
    BigDecimal averageBaseRentPerSquareMetre,
    Money baseRentProjection,
    Money yearlyBaseRentDue) {

  public DashboardFigures {
    rentedUnitsByType = Map.copyOf(rentedUnitsByType);
  }
}
