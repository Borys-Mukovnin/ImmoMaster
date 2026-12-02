package de.immomaster.reporting.internal;

import de.immomaster.common.Money;
import de.immomaster.masterdata.UnitType;
import de.immomaster.reporting.DashboardFigures;
import de.immomaster.reporting.DashboardService;
import de.immomaster.reporting.internal.query.DashboardQueries;
import de.immomaster.reporting.internal.query.DashboardQueries.ComponentRow;
import de.immomaster.reporting.internal.query.DashboardQueries.OccupancyRow;
import de.immomaster.reporting.internal.query.DashboardQueries.UnitRow;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class DashboardServiceImpl implements DashboardService {

  private static final String RESIDENTIAL = "RESIDENTIAL";
  private static final Set<String> PREPAYMENT_TYPES =
      Set.of("PREPAYMENT_OPERATING", "PREPAYMENT_HEATING", "PREPAYMENT_UTILITIES");

  private final DashboardQueries queries;

  DashboardServiceImpl(DashboardQueries queries) {
    this.queries = queries;
  }

  @Override
  public DashboardFigures keyFigures(Long propertyId, LocalDate referenceDate) {
    List<UnitRow> units = queries.unitsInStock(propertyId, referenceDate);
    List<OccupancyRow> occupancies = queries.occupancies(propertyId, referenceDate);
    int persons = queries.personCount(propertyId, referenceDate);
    List<ComponentRow> components = queries.rentComponents(propertyId, Year.from(referenceDate));
    return compute(propertyId, referenceDate, units, occupancies, persons, components);
  }

  /** Pure calculation, separate from the queries so it can be tested with plain rows. */
  static DashboardFigures compute(
      Long propertyId,
      LocalDate referenceDate,
      List<UnitRow> units,
      List<OccupancyRow> occupancies,
      int persons,
      List<ComponentRow> components) {

    Set<Long> activeLeases =
        occupancies.stream().map(OccupancyRow::leaseId).collect(Collectors.toSet());
    Set<Long> residentialLeases =
        occupancies.stream()
            .filter(o -> RESIDENTIAL.equals(o.leaseType()))
            .map(OccupancyRow::leaseId)
            .collect(Collectors.toSet());

    // Occupied share per unit (several leases may share a unit, F-16); capped at 1.
    Map<Long, BigDecimal> shareByUnit = new HashMap<>();
    Map<Long, BigDecimal> residentialShareByUnit = new HashMap<>();
    for (OccupancyRow o : occupancies) {
      shareByUnit.merge(o.unitId(), o.share(), BigDecimal::add);
      if (residentialLeases.contains(o.leaseId())) {
        residentialShareByUnit.merge(o.unitId(), o.share(), BigDecimal::add);
      }
    }

    BigDecimal totalArea = BigDecimal.ZERO;
    BigDecimal rentedArea = BigDecimal.ZERO;
    BigDecimal residentialRentedArea = BigDecimal.ZERO;
    BigDecimal occupiedUnits = BigDecimal.ZERO;
    int vacantUnits = 0;
    Map<UnitType, Integer> rentedByType = new EnumMap<>(UnitType.class);
    for (UnitRow unit : units) {
      BigDecimal share = cap(shareByUnit.getOrDefault(unit.unitId(), BigDecimal.ZERO));
      occupiedUnits = occupiedUnits.add(share);
      if (share.signum() == 0) {
        vacantUnits++;
      } else {
        rentedByType.merge(unit.unitType(), 1, Integer::sum);
      }
      if (unit.livingArea() != null) {
        totalArea = totalArea.add(unit.livingArea());
        rentedArea = rentedArea.add(unit.livingArea().multiply(share));
        BigDecimal residentialShare =
            cap(residentialShareByUnit.getOrDefault(unit.unitId(), BigDecimal.ZERO));
        residentialRentedArea =
            residentialRentedArea.add(unit.livingArea().multiply(residentialShare));
      }
    }

    Money baseRent = Money.ZERO;
    Money residentialBaseRent = Money.ZERO;
    Money additionalRent = Money.ZERO;
    Money prepayments = Money.ZERO;
    Money yearlyBaseRentDue = Money.ZERO;
    for (ComponentRow c : components) {
      Money amount = Money.of(c.monthlyAmount());
      if ("BASE_RENT".equals(c.componentType())) {
        yearlyBaseRentDue = yearlyBaseRentDue.plus(dueInYear(c, Year.from(referenceDate)));
      }
      if (!activeLeases.contains(c.leaseId()) || !covers(c, referenceDate)) {
        continue;
      }
      switch (c.componentType()) {
        case "BASE_RENT" -> {
          baseRent = baseRent.plus(amount);
          if (residentialLeases.contains(c.leaseId())) {
            residentialBaseRent = residentialBaseRent.plus(amount);
          }
        }
        case "ADDITIONAL_RENT" -> additionalRent = additionalRent.plus(amount);
        default -> {
          if (PREPAYMENT_TYPES.contains(c.componentType())) {
            prepayments = prepayments.plus(amount);
          }
        }
      }
    }

    BigDecimal unitCount = BigDecimal.valueOf(units.size());
    return new DashboardFigures(
        propertyId,
        referenceDate,
        activeLeases.size(),
        persons,
        totalArea,
        rentedArea,
        ratio(totalArea.subtract(rentedArea), totalArea),
        units.size(),
        vacantUnits,
        ratio(unitCount.subtract(occupiedUnits), unitCount),
        rentedByType,
        baseRent,
        additionalRent,
        prepayments,
        baseRent.plus(additionalRent).plus(prepayments),
        residentialRentedArea.signum() == 0
            ? null
            : residentialBaseRent
                .amount()
                .divide(residentialRentedArea, Money.INTERMEDIATE_SCALE, Money.ROUNDING),
        baseRent.times(12),
        yearlyBaseRentDue.rounded());
  }

  /** Whether the component's condition period and the lease both run on the date. */
  private static boolean covers(ComponentRow c, LocalDate date) {
    return !date.isBefore(c.validFrom())
        && (c.validTo() == null || !date.isAfter(c.validTo()))
        && !date.isBefore(c.leaseStart())
        && (c.leaseEnd() == null || !date.isAfter(c.leaseEnd()));
  }

  /**
   * Amount of a monthly component due in the year: full months count fully, partial months pro rata
   * by day (R-10: Monatsbetrag × genutzte Tage / Monatstage). Unrounded.
   */
  static Money dueInYear(ComponentRow c, Year year) {
    LocalDate from = latest(year.atDay(1), c.validFrom(), c.leaseStart());
    LocalDate to = earliest(year.atMonth(12).atEndOfMonth(), c.validTo(), c.leaseEnd());
    Money total = Money.ZERO;
    for (YearMonth month = YearMonth.from(from);
        !month.isAfter(YearMonth.from(to));
        month = month.plusMonths(1)) {
      LocalDate start = latest(month.atDay(1), from);
      LocalDate end = earliest(month.atEndOfMonth(), to);
      if (end.isBefore(start)) {
        continue;
      }
      long days = end.toEpochDay() - start.toEpochDay() + 1;
      Money amount = Money.of(c.monthlyAmount());
      total =
          days == month.lengthOfMonth()
              ? total.plus(amount)
              : total.plus(amount.times(BigDecimal.valueOf(days)).dividedBy(month.lengthOfMonth()));
    }
    return total;
  }

  private static BigDecimal cap(BigDecimal share) {
    return share.min(BigDecimal.ONE);
  }

  private static BigDecimal ratio(BigDecimal part, BigDecimal whole) {
    return whole.signum() == 0
        ? BigDecimal.ZERO
        : part.divide(whole, Money.INTERMEDIATE_SCALE, RoundingMode.HALF_UP);
  }

  private static LocalDate latest(LocalDate first, LocalDate... others) {
    LocalDate result = first;
    for (LocalDate other : others) {
      if (other != null && other.isAfter(result)) {
        result = other;
      }
    }
    return result;
  }

  private static LocalDate earliest(LocalDate first, LocalDate... others) {
    LocalDate result = first;
    for (LocalDate other : others) {
      if (other != null && other.isBefore(result)) {
        result = other;
      }
    }
    return result;
  }
}
