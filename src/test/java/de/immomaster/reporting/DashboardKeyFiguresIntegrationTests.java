package de.immomaster.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.Money;
import de.immomaster.masterdata.UnitType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

/**
 * F-60 key figures against the synthetic reference property ({@code
 * reporting/reference-property-2025.sql}). Each test runs in a rolled-back transaction.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
@Sql("/reporting/reference-property-2025.sql")
class DashboardKeyFiguresIntegrationTests {

  private static final long REFERENCE_PROPERTY = 9001;
  private static final long VACANCY_PROPERTY = 9002;
  private static final long DEACTIVATED_PROPERTY = 9003;
  private static final LocalDate END_2025 = LocalDate.of(2025, 12, 31);

  @Autowired DashboardService dashboard;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("T-18: reference property at 31.12.2025 shows the acceptance values")
  void t18ReferenceValues() {
    DashboardFigures figures = dashboard.keyFigures(REFERENCE_PROPERTY, END_2025);

    assertThat(figures.activeLeases()).isEqualTo(6);
    assertThat(figures.persons()).isEqualTo(9);
    assertThat(figures.rentedArea()).isEqualByComparingTo("387");
    assertThat(figures.baseRent()).isEqualTo(Money.of("2800"));
    assertThat(figures.additionalRent()).isEqualTo(Money.of("185"));
    assertThat(figures.prepayments()).isEqualTo(Money.of("1175"));
    assertThat(figures.grossRent()).isEqualTo(Money.of("4160"));
    assertThat(figures.averageBaseRentPerSquareMetre().setScale(2, RoundingMode.HALF_UP))
        .isEqualByComparingTo("7.24");
    assertThat(figures.baseRentProjection()).isEqualTo(Money.of("33600"));
    assertThat(figures.yearlyBaseRentDue()).isEqualTo(Money.of("33350"));
  }

  @Test
  @DisplayName("F-60: reference property is fully let, incl. 6 parking spaces and 2 garages")
  void referencePropertyOccupancy() {
    DashboardFigures figures = dashboard.keyFigures(REFERENCE_PROPERTY, END_2025);

    assertThat(figures.unitCount()).isEqualTo(14);
    assertThat(figures.vacantUnitCount()).isZero();
    assertThat(figures.vacancyRateByArea()).isEqualByComparingTo("0");
    assertThat(figures.vacancyRateByUnits()).isEqualByComparingTo("0");
    assertThat(figures.rentedUnitsByType())
        .containsEntry(UnitType.APARTMENT, 6)
        .containsEntry(UnitType.PARKING_SPACE, 6)
        .containsEntry(UnitType.GARAGE, 2);
  }

  @Test
  @DisplayName("T-17: the condition period valid at the reference date counts (360 -> 385)")
  void t17ConditionPeriodAtReferenceDate() {
    DashboardFigures october = dashboard.keyFigures(REFERENCE_PROPERTY, LocalDate.of(2025, 10, 31));
    DashboardFigures november = dashboard.keyFigures(REFERENCE_PROPERTY, LocalDate.of(2025, 11, 1));

    assertThat(october.baseRent()).isEqualTo(Money.of("2775"));
    assertThat(november.baseRent()).isEqualTo(Money.of("2800"));
    assertThat(october.prepayments()).isEqualTo(Money.of("1200"));
    assertThat(november.prepayments()).isEqualTo(Money.of("1175"));
    // The yearly due covers the whole year regardless of the reference date's month.
    assertThat(october.yearlyBaseRentDue()).isEqualTo(Money.of("33350"));
  }

  @Test
  @DisplayName("F-60: on the last day of a lease it still counts; the successor not yet (T-01)")
  void tenantChangeOnEgL() {
    DashboardFigures july = dashboard.keyFigures(REFERENCE_PROPERTY, LocalDate.of(2025, 7, 31));

    assertThat(july.activeLeases()).isEqualTo(6);
    assertThat(july.persons()).isEqualTo(10);
    assertThat(july.rentedArea()).isEqualByComparingTo("387");
    assertThat(july.baseRent()).isEqualTo(Money.of("2775"));
  }

  @Test
  @DisplayName(
      "E-10: vacancy by area and units; blocked counts as vacant, not-yet-rentable is excluded")
  void vacancy() {
    DashboardFigures figures = dashboard.keyFigures(VACANCY_PROPERTY, END_2025);

    assertThat(figures.unitCount()).isEqualTo(4);
    assertThat(figures.totalArea()).isEqualByComparingTo("250");
    assertThat(figures.rentedArea()).isEqualByComparingTo("150");
    assertThat(figures.vacancyRateByArea()).isEqualByComparingTo("0.4");
    assertThat(figures.vacantUnitCount()).isEqualTo(2);
    assertThat(figures.vacancyRateByUnits()).isEqualByComparingTo("0.5");
    assertThat(figures.activeLeases()).as("draft lease ignored").isEqualTo(3);
    assertThat(figures.baseRent()).isEqualTo(Money.of("1100"));
    assertThat(figures.averageBaseRentPerSquareMetre())
        .isEqualByComparingTo(
            new BigDecimal("1100").divide(new BigDecimal("150"), 10, RoundingMode.HALF_UP));
    assertThat(figures.yearlyBaseRentDue()).isEqualTo(Money.of("13200"));
  }

  @Test
  @DisplayName("F-60: 'all properties' adds up the figures of every active property")
  void allPropertiesIsSumOfProperties() {
    DashboardFigures all = dashboard.keyFigures(null, END_2025);
    List<DashboardFigures> perProperty =
        jdbc.queryForList("SELECT id FROM property WHERE active", Long.class).stream()
            .map(id -> dashboard.keyFigures(id, END_2025))
            .toList();

    assertThat(all.propertyId()).isNull();
    assertThat(all.activeLeases())
        .isEqualTo(perProperty.stream().mapToInt(DashboardFigures::activeLeases).sum());
    assertThat(all.unitCount())
        .isEqualTo(perProperty.stream().mapToInt(DashboardFigures::unitCount).sum());
    assertThat(all.grossRent())
        .isEqualTo(Money.sum(perProperty.stream().map(DashboardFigures::grossRent).toList()));
    assertThat(all.yearlyBaseRentDue())
        .isEqualTo(
            Money.sum(perProperty.stream().map(DashboardFigures::yearlyBaseRentDue).toList()));
    assertThat(all.rentedArea())
        .isEqualByComparingTo(
            perProperty.stream()
                .map(DashboardFigures::rentedArea)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
  }

  @Test
  @DisplayName("F-60/F-01: a deactivated property is left out of 'all' but shows when chosen")
  void deactivatedProperty() {
    DashboardFigures sold = dashboard.keyFigures(DEACTIVATED_PROPERTY, END_2025);
    DashboardFigures all = dashboard.keyFigures(null, END_2025);
    List<DashboardFigures> everyProperty =
        jdbc.queryForList("SELECT id FROM property", Long.class).stream()
            .map(id -> dashboard.keyFigures(id, END_2025))
            .toList();

    assertThat(sold.activeLeases()).isEqualTo(1);
    assertThat(sold.persons()).isZero();
    assertThat(sold.unitCount()).isEqualTo(1);
    assertThat(sold.baseRent()).isEqualTo(Money.of("500"));
    assertThat(all.activeLeases())
        .isEqualTo(
            everyProperty.stream().mapToInt(DashboardFigures::activeLeases).sum()
                - sold.activeLeases());
    assertThat(all.unitCount())
        .isEqualTo(
            everyProperty.stream().mapToInt(DashboardFigures::unitCount).sum() - sold.unitCount());
    assertThat(all.baseRent())
        .isEqualTo(
            Money.sum(everyProperty.stream().map(DashboardFigures::baseRent).toList())
                .minus(sold.baseRent()));
    assertThat(all.yearlyBaseRentDue())
        .isEqualTo(
            Money.sum(everyProperty.stream().map(DashboardFigures::yearlyBaseRentDue).toList())
                .minus(sold.yearlyBaseRentDue()));
  }

  @Test
  @DisplayName("F-60: a property without units or leases has zero figures and no average")
  void emptyProperty() {
    long empty =
        jdbc.queryForObject(
            "INSERT INTO property (name, street, house_number, postal_code, city)"
                + " VALUES ('Leer', 'Weg', '1', '42651', 'Solingen') RETURNING id",
            Long.class);

    DashboardFigures figures = dashboard.keyFigures(empty, END_2025);

    assertThat(figures.activeLeases()).isZero();
    assertThat(figures.unitCount()).isZero();
    assertThat(figures.grossRent()).isEqualTo(Money.ZERO);
    assertThat(figures.vacancyRateByArea()).isEqualByComparingTo("0");
    assertThat(figures.averageBaseRentPerSquareMetre()).isNull();
  }
}
