package de.immomaster.admin.internal.parameter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.immomaster.common.error.BusinessException;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** F-84: validation and display of the system parameter values. */
class ParameterRulesTest {

  private static final String ORDER = "ledger.allocation-order";
  private static final String TIERS = "costs.co2-tiers";

  private static String normalize(String key, String value) {
    return ParameterRules.find(key).orElseThrow().normalize(value);
  }

  private static String display(String key, String value) {
    return ParameterRules.find(key).orElseThrow().display(value);
  }

  @Test
  @DisplayName("F-84/E-03: a changed allocation order with all five components is accepted")
  void validOrder() {
    String baseRentFirst =
        "BASE_RENT, ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,PREPAYMENT_UTILITIES";
    assertThat(normalize(ORDER, baseRentFirst))
        .isEqualTo(
            "BASE_RENT,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,"
                + "PREPAYMENT_UTILITIES");
    assertThat(display(ORDER, normalize(ORDER, baseRentFirst)))
        .startsWith("Kaltmiete → Zusatzmiete → Vorauszahlung Betriebskosten");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "BASE_RENT",
        // one missing
        "BASE_RENT,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING",
        // one twice
        "BASE_RENT,BASE_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,PREPAYMENT_UTILITIES",
        "BASE_RENT,BASE_RENT,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,"
            + "PREPAYMENT_UTILITIES",
        // not a rent component
        "SETTLEMENT_BALANCE,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,"
            + "PREPAYMENT_UTILITIES",
        "KALTMIETE,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,PREPAYMENT_UTILITIES",
        "BASE_RENT,ADDITIONAL_RENT,PREPAYMENT_OPERATING,PREPAYMENT_HEATING,PREPAYMENT_UTILITIES,"
      })
  @DisplayName("F-84/E-03: an allocation order without each component exactly once is rejected")
  void invalidOrder(String value) {
    assertThatThrownBy(() -> normalize(ORDER, value))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("genau einmal");
  }

  @Test
  @DisplayName("F-84/R-09: valid CO2 tiers are stored without spaces and trailing zeros")
  void validTiers() {
    assertThat(normalize(TIERS, "0:0, 12.50 : 10.0,17:100")).isEqualTo("0:0,12.5:10,17:100");
    assertThat(display(TIERS, "0:0,12.5:10")).isEqualTo("ab 0 kg/m²: 0 %; ab 12,5 kg/m²: 10 %");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "''              | Stufe 1",
        "5:0,12:10       | erste Untergrenze muss 0",
        "0:0,12:10,12:20 | Stufe 3: Die Untergrenze muss größer",
        "0:0,17:10,12:20 | Stufe 3: Die Untergrenze muss größer",
        "0:0,12:101      | Stufe 2: Der Vermieteranteil",
        "0:0,12:-1       | Stufe 2: Der Vermieteranteil",
        "0:0,12:         | Stufe 2: Der Vermieteranteil",
        "0:0,:10         | Stufe 2: Die Untergrenze",
        "0:0,1e2:10      | Stufe 2: Die Untergrenze",
        "0:0,12          | Stufe 2: Bitte Untergrenze und Vermieteranteil",
        "0:0,,12:10      | Stufe 2"
      })
  @DisplayName("F-84/R-09: invalid CO2 tiers are rejected and the message names the tier")
  void invalidTiers(String value, String message) {
    assertThatThrownBy(() -> normalize(TIERS, value))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining(message);
  }

  @Test
  @DisplayName("F-84/R-09: at most 20 CO2 tiers")
  void tooManyTiers() {
    String tiers =
        IntStream.range(0, Co2TiersRule.MAX_TIERS)
            .mapToObj(i -> i + ":" + i)
            .collect(Collectors.joining(","));
    assertThat(normalize(TIERS, tiers)).isEqualTo(tiers);
    assertThatThrownBy(() -> normalize(TIERS, tiers + ",99:99"))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("höchstens 20");
  }

  @ParameterizedTest
  @CsvSource({
    "reporting.arrears-notice-days, 0, 0",
    "reporting.arrears-notice-days, 60, 60",
    "reporting.arrears-notice-days, ' 007 ', 7",
    "reporting.arrears-warning-monthly-rents, 0.50, 0.5",
    "reporting.arrears-warning-monthly-rents, 12, 12",
    "settlement.deadline-months, 1, 1",
    "settlement.deadline-months, 24, 24",
    "admin.retention.audit-log-months, 6, 6",
    "document.rent-cap-percent, 15.0, 15"
  })
  @DisplayName("F-84: numbers in the range are accepted and normalized")
  void validNumbers(String key, String value, String stored) {
    assertThat(normalize(key, value)).isEqualTo(stored);
  }

  @ParameterizedTest
  @CsvSource({
    "reporting.arrears-notice-days, 61",
    "reporting.arrears-notice-days, -1",
    "reporting.arrears-notice-days, 5.5",
    "reporting.arrears-notice-days, 1.000",
    "reporting.arrears-notice-days, ''",
    "reporting.arrears-notice-days, fünf",
    "reporting.arrears-warning-monthly-rents, 0",
    "reporting.arrears-warning-monthly-rents, 1.234",
    "reporting.arrears-warning-monthly-rents, 1e1",
    "settlement.deadline-months, 0",
    "settlement.deadline-months, 25",
    "settlement.deadline-warning-months, 13",
    "lease.deposit-max-net-base-rents, 0",
    "admin.retention.person-months, 0",
    "admin.retention.documents-years, 0",
    "admin.retention.audit-log-months, 1",
    "admin.retention.user-months, 5",
    "admin.retention.user-months, 99999999999",
    "document.rent-cap-percent, 100.01"
  })
  @DisplayName("F-84: numbers outside the range or in another format are rejected")
  void invalidNumbers(String key, String value) {
    assertThatThrownBy(() -> normalize(key, value))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("Erlaubt:");
  }

  @Test
  @DisplayName("F-84: numbers are shown with a decimal comma and their unit")
  void displaysNumbers() {
    assertThat(display("reporting.arrears-warning-monthly-rents", "0.5"))
        .isEqualTo("0,5 Monatsmieten");
    assertThat(display("settlement.deadline-months", "12")).isEqualTo("12 Monate");
  }
}
