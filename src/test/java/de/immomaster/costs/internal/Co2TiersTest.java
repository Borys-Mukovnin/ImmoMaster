package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.parameter.SystemParameters;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The CO2 tier table (R-09) parsed from the system parameter. */
class Co2TiersTest {

  /** The seeded value of {@code costs.co2-tiers}. */
  private static final String SEED = "0:0,12:10,17:20,22:30,27:40,32:50,37:60,42:70,47:80,52:95";

  private static Co2Tiers tiers(String value) {
    return Co2Tiers.from(SystemParameters.of(Map.of(Co2Tiers.PARAMETER, value)));
  }

  @ParameterizedTest(name = "{0} kg/m²·a → {1} %")
  @CsvSource({
    "0, 0",
    "11.99, 0",
    "11.9999999999, 0",
    "12.00, 10",
    "16.99, 10",
    "17, 20",
    "19, 20",
    "21.99, 20",
    "22, 30",
    "27, 40",
    "32, 50",
    "37, 60",
    "42, 70",
    "47, 80",
    "51.99, 80",
    "52.00, 95",
    "300, 95"
  })
  @DisplayName("R-09: landlord share per tier, boundaries exact")
  void tiers(String specificEmissions, String percent) {
    assertThat(tiers(SEED).landlordSharePercent(new BigDecimal(specificEmissions)))
        .isEqualByComparingTo(percent);
  }

  @Test
  @DisplayName("R-09: the table is maintainable: a changed parameter changes the shares")
  void maintainable() {
    Co2Tiers changed = tiers("0:5, 10:50");

    assertThat(changed.landlordSharePercent(new BigDecimal("9.99"))).isEqualByComparingTo("5");
    assertThat(changed.landlordSharePercent(BigDecimal.TEN)).isEqualByComparingTo("50");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "12:10",
        "0:0,12",
        "0:0,x:10",
        "0:0,12:101",
        "0:0,12:-1",
        "0:0,17:20,12:10",
        "0:0,12:10,12:20"
      })
  @DisplayName("R-09: an invalid tier table is reported in German")
  void invalid(String value) {
    assertThatThrownBy(() -> tiers(value))
        .isInstanceOf(BusinessException.class)
        .hasMessage("Der Systemparameter costs.co2-tiers (CO2-Stufenmodell) ist ungültig.");
  }

  @Test
  @DisplayName("R-09: a missing tier table is reported in German")
  void missing() {
    assertThatThrownBy(() -> Co2Tiers.from(SystemParameters.of(Map.of())))
        .isInstanceOf(BusinessException.class);
    assertThatThrownBy(() -> Co2Tiers.parse(List.of())).isInstanceOf(BusinessException.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"Holzpellets", "Pellets", "Holz-Pellets", "Scheitholz", "Hackschnitzel"})
  @DisplayName("E-07: wood fuels are recognised in the free-text fuel type")
  void woodFuels(String fuel) {
    assertThat(CostServiceImpl.isWoodFuel(fuel)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"Heizöl", "Erdgas", "Fernwärme", "Flüssiggas"})
  @DisplayName("E-07: fossil fuels are not wood fuels")
  void fossilFuels(String fuel) {
    assertThat(CostServiceImpl.isWoodFuel(fuel)).isFalse();
  }
}
