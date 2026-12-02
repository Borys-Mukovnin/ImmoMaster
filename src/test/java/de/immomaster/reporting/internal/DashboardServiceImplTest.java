package de.immomaster.reporting.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.common.Money;
import de.immomaster.masterdata.UnitType;
import de.immomaster.reporting.DashboardFigures;
import de.immomaster.reporting.internal.query.DashboardQueries.ComponentRow;
import de.immomaster.reporting.internal.query.DashboardQueries.OccupancyRow;
import de.immomaster.reporting.internal.query.DashboardQueries.UnitRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DashboardServiceImplTest {

  private static final LocalDate REFERENCE = LocalDate.of(2025, 12, 31);

  @Test
  @DisplayName("R-10: yearly due counts full months fully and partial months pro rata by day")
  void yearlyDueProRata() {
    // Lease from 16.04.2025: April 15/30 days, May-December full.
    ComponentRow fromMidApril =
        component(LocalDate.of(2025, 4, 16), null, LocalDate.of(2025, 4, 16), null, "600");
    assertThat(DashboardServiceImpl.dueInYear(fromMidApril, Year.of(2025)).rounded())
        .isEqualTo(Money.of("5100.00")); // 300 + 8 x 600

    // Lease ending 10.02.2025: January full, February 10/28 days.
    ComponentRow untilFebruary =
        component(
            LocalDate.of(2020, 1, 1),
            LocalDate.of(2025, 2, 10),
            LocalDate.of(2020, 1, 1),
            null,
            "280");
    assertThat(DashboardServiceImpl.dueInYear(untilFebruary, Year.of(2025)).rounded())
        .isEqualTo(Money.of("380.00")); // 280 + 100
  }

  @Test
  @DisplayName("R-10: condition period outside the year contributes nothing")
  void yearlyDueOutsideYear() {
    ComponentRow old =
        component(
            LocalDate.of(2020, 1, 1),
            null,
            LocalDate.of(2020, 1, 1),
            LocalDate.of(2024, 12, 31),
            "500");
    assertThat(DashboardServiceImpl.dueInYear(old, Year.of(2025))).isEqualTo(Money.ZERO);
  }

  @Test
  @DisplayName("F-16: shares over 1 on a unit are capped, so rented area never exceeds the unit")
  void shareCappedAtOne() {
    DashboardFigures figures =
        DashboardServiceImpl.compute(
            1L,
            REFERENCE,
            List.of(new UnitRow(1, UnitType.APARTMENT, new BigDecimal("80"))),
            List.of(
                new OccupancyRow(10, "RESIDENTIAL", 1, new BigDecimal("0.75")),
                new OccupancyRow(11, "RESIDENTIAL", 1, new BigDecimal("0.75"))),
            2,
            List.of());

    assertThat(figures.rentedArea()).isEqualByComparingTo("80");
    assertThat(figures.vacancyRateByArea()).isEqualByComparingTo("0");
    assertThat(figures.activeLeases()).isEqualTo(2);
  }

  @Test
  @DisplayName("F-60: garage leases count as leases but not for the base rent per m²")
  void garageLeaseNotInAveragePerSquareMetre() {
    DashboardFigures figures =
        DashboardServiceImpl.compute(
            1L,
            REFERENCE,
            List.of(
                new UnitRow(1, UnitType.APARTMENT, new BigDecimal("50")),
                new UnitRow(2, UnitType.GARAGE, null)),
            List.of(
                new OccupancyRow(10, "RESIDENTIAL", 1, BigDecimal.ONE),
                new OccupancyRow(11, "GARAGE_PARKING", 2, BigDecimal.ONE)),
            2,
            List.of(
                lease(10, "RESIDENTIAL", "BASE_RENT", "500"),
                lease(11, "GARAGE_PARKING", "BASE_RENT", "60")));

    assertThat(figures.activeLeases()).isEqualTo(2);
    assertThat(figures.baseRent()).isEqualTo(Money.of("560"));
    assertThat(figures.averageBaseRentPerSquareMetre()).isEqualByComparingTo("10");
    assertThat(figures.rentedUnitsByType())
        .containsEntry(UnitType.APARTMENT, 1)
        .containsEntry(UnitType.GARAGE, 1);
  }

  private static ComponentRow component(
      LocalDate leaseStart,
      LocalDate leaseEnd,
      LocalDate validFrom,
      LocalDate validTo,
      String amount) {
    return new ComponentRow(
        1,
        "RESIDENTIAL",
        leaseStart,
        leaseEnd,
        validFrom,
        validTo,
        "BASE_RENT",
        new BigDecimal(amount));
  }

  private static ComponentRow lease(long id, String leaseType, String type, String amount) {
    LocalDate start = LocalDate.of(2025, 1, 1);
    return new ComponentRow(id, leaseType, start, null, start, null, type, new BigDecimal(amount));
  }
}
