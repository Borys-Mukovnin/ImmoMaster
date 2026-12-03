package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** #62: heating settings and total living area for the heating and CO2 costs. Rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class HeatingSettingsIntegrationTests {

  @Autowired JdbcTemplate jdbc;
  @Autowired PropertyService properties;

  @Test
  @DisplayName("E-06: consumption share 70 % and AGT are the defaults; heating and fuel optional")
  void defaults() {
    long id = insertProperty();

    HeatingSettings settings = properties.heatingSettings(id).orElseThrow();

    assertThat(settings.propertyId()).isEqualTo(id);
    assertThat(settings.heatingConsumptionShare()).isEqualByComparingTo("70");
    assertThat(settings.baseCostAllocationKey()).isEqualTo(BaseCostAllocationKey.AGT);
    assertThat(settings.heatingType()).isNull();
    assertThat(settings.fuelType()).isNull();
  }

  @Test
  @DisplayName("F-34/F-35: the property's own settings, also when it is deactivated")
  void ownSettings() {
    long id = insertProperty();
    jdbc.update(
        "UPDATE property SET heating_type = 'Zentralheizung', fuel_type = 'Holzpellets',"
            + " heating_consumption_share = 52.5, base_cost_allocation_key = 'NHN', active = FALSE"
            + " WHERE id = ?",
        id);

    HeatingSettings settings = properties.heatingSettings(id).orElseThrow();

    assertThat(settings.heatingConsumptionShare()).isEqualByComparingTo("52.5");
    assertThat(settings.baseCostAllocationKey()).isEqualTo(BaseCostAllocationKey.NHN);
    assertThat(settings.heatingType()).isEqualTo("Zentralheizung");
    assertThat(settings.fuelType()).isEqualTo("Holzpellets");
    assertThat(properties.heatingSettings(-1)).isEmpty();
  }

  @Test
  @DisplayName("F-01/R-09: total living area is the sum over the property's units only")
  void totalLivingArea() {
    long id = insertProperty();
    insertUnit(id, "EG_L", "APARTMENT", "58.25", null, null);
    insertUnit(id, "EG_R", "APARTMENT", "79.50", null, null);
    insertUnit(id, "G1", "GARAGE", null, null, null);
    insertUnit(insertProperty(), "EG_L", "APARTMENT", "100", null, null);

    assertThat(properties.totalLivingArea(id)).isEqualByComparingTo("137.75");
  }

  @Test
  @DisplayName("F-01: total living area at a reference date; first and last rentable day count")
  void totalLivingAreaAtReferenceDate() {
    long id = insertProperty();
    long always = insertUnit(id, "EG", "APARTMENT", "50", null, null);
    insertUnit(id, "DG", "APARTMENT", "30", "2025-07-01", null);
    insertUnit(id, "KG", "APARTMENT", "20", null, "2025-06-30");
    jdbc.update(
        "INSERT INTO unit_block (rental_unit_id, valid_from, reason)"
            + " VALUES (?, DATE '2025-01-01', 'Renovierung')",
        always);

    assertThat(properties.totalLivingArea(id, LocalDate.of(2025, 6, 30)))
        .as("blocked EG and KG on its last day")
        .isEqualByComparingTo("70");
    assertThat(properties.totalLivingArea(id, LocalDate.of(2025, 7, 1)))
        .as("blocked EG and DG from its first day")
        .isEqualByComparingTo("80");
    assertThat(properties.totalLivingArea(id)).isEqualByComparingTo("100");
  }

  @Test
  @DisplayName("F-01: total living area is 0 without units, not null")
  void totalLivingAreaWithoutUnits() {
    long id = insertProperty();

    assertThat(properties.totalLivingArea(id)).isEqualByComparingTo("0");
    assertThat(properties.totalLivingArea(id, LocalDate.of(2025, 12, 31)))
        .isEqualByComparingTo("0");
    assertThat(properties.totalLivingArea(-1)).isEqualByComparingTo("0");
  }

  private long insertProperty() {
    return jdbc.queryForObject(
        "INSERT INTO property (name, street, house_number, postal_code, city)"
            + " VALUES ('Heizhaus', 'Teststraße', '62', '42651', 'Solingen') RETURNING id",
        Long.class);
  }

  private long insertUnit(
      long propertyId, String code, String type, String area, String from, String until) {
    return jdbc.queryForObject(
        "INSERT INTO rental_unit (property_id, code, unit_type, living_area, rentable_from,"
            + " rentable_until) VALUES (?, ?, ?, CAST(? AS NUMERIC), CAST(? AS DATE),"
            + " CAST(? AS DATE)) RETURNING id",
        Long.class,
        propertyId,
        code,
        type,
        area,
        from,
        until);
  }
}
