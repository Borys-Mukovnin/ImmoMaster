package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Field rules of units and blocks, as the form and the CSV import check them (F-02, BR-11). */
class RentalUnitDataTest {

  private static final LocalDate JAN_1 = LocalDate.of(2026, 1, 1);

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  @DisplayName("BR-01: an apartment without living area is rejected at the field")
  void apartmentNeedsLivingArea() {
    assertThat(errors(unit("EG_L", UnitType.APARTMENT, null)))
        .containsExactly("livingArea: Bei Wohnungen ist die Wohnfläche Pflicht.");
    assertThat(errors(unit("EG_L", UnitType.APARTMENT, "0.01"))).isEmpty();
  }

  @ParameterizedTest
  @EnumSource(value = UnitType.class, names = "APARTMENT", mode = EnumSource.Mode.EXCLUDE)
  @DisplayName("BR-01/E-15: garages, parking spaces, storage and other units need no living area")
  void otherTypesWithoutLivingArea(UnitType type) {
    assertThat(errors(unit("G1", type, null))).isEmpty();
    assertThat(errors(unit("G1", type, "12.5"))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "0.00", "-1"})
  @DisplayName("BR-01: a living area must be greater than 0, whatever the type")
  void livingAreaPositive(String area) {
    for (UnitType type : UnitType.values()) {
      assertThat(errors(unit("X1", type, area)))
          .containsExactly("livingArea: Die Wohnfläche muss größer als 0 sein.");
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"50.005", "123456789"})
  @DisplayName("F-02: a living area that doesn't fit is rejected instead of rounded silently")
  void livingAreaDigits(String area) {
    assertThat(errors(unit("EG_L", UnitType.APARTMENT, area)))
        .containsExactly(
            "livingArea: Die Wohnfläche darf höchstens 8 Vor- und 2 Nachkommastellen haben.");
  }

  @Test
  @DisplayName("F-02: rentable until may equal rentable from, but not be before it")
  void rentablePeriod() {
    assertThat(errors(unit(JAN_1, JAN_1.minusDays(1))))
        .containsExactly("rentableUntil: „Vermietbar bis“ darf nicht vor „vermietbar ab“ liegen.");
    assertThat(errors(unit(JAN_1, JAN_1))).isEmpty();
    assertThat(errors(unit(JAN_1, null))).isEmpty();
    assertThat(errors(unit(null, JAN_1))).isEmpty();
  }

  @Test
  @DisplayName("F-02: code and type are required; all problems are reported at once")
  void requiredFields() {
    assertThat(errors(unit(" ", null, null)))
        .containsExactly("code: Bitte ein Kürzel angeben.", "unitType: Bitte einen Typ auswählen.");
    assertThat(
            errors(
                new RentalUnitData(
                    "EG_L", UnitType.APARTMENT, null, null, null, JAN_1, JAN_1.minusDays(1))))
        .hasSize(2);
  }

  @ParameterizedTest
  @ValueSource(strings = {"A|B", "A;B", "A:B"})
  @DisplayName("F-83: a code can't contain the separators of the CSV files")
  void codeWithoutSeparators(String code) {
    assertThat(errors(unit(code, UnitType.GARAGE, null)))
        .containsExactly("code: Das Kürzel darf kein „|“, kein „;“ und kein „:“ enthalten.");
  }

  @Test
  @DisplayName("F-02: texts are stripped, blank texts become empty fields, lengths are limited")
  void texts() {
    RentalUnitData data =
        new RentalUnitData(" EG_L ", UnitType.GARAGE, " ", null, " Z-1, Z-2 ", null, null);
    assertThat(data.code()).isEqualTo("EG_L");
    assertThat(data.location()).isNull();
    assertThat(data.meterNumbers()).isEqualTo("Z-1, Z-2");

    assertThat(
            errors(
                new RentalUnitData(
                    "x".repeat(31),
                    UnitType.GARAGE,
                    "x".repeat(201),
                    null,
                    "x".repeat(501),
                    null,
                    null)))
        .hasSize(3);
  }

  @Test
  @DisplayName("F-02: a block needs start and reason; the end is optional and not before the start")
  void block() {
    assertThat(errors(new UnitBlockData(null, null, " ")))
        .containsExactly(
            "reason: Bitte einen Grund für die Sperre angeben.",
            "validFrom: Bitte den Beginn der Sperre angeben.");
    assertThat(errors(new UnitBlockData(JAN_1, JAN_1.minusDays(1), "Renovierung")))
        .containsExactly("validTo: Das Ende der Sperre darf nicht vor dem Beginn liegen.");
    assertThat(errors(new UnitBlockData(JAN_1, JAN_1, "Renovierung"))).isEmpty();
    assertThat(errors(new UnitBlockData(JAN_1, null, "Renovierung"))).isEmpty();
    assertThat(errors(new UnitBlockData(JAN_1, null, "x".repeat(501)))).hasSize(1);
  }

  private static RentalUnitData unit(String code, UnitType type, String livingArea) {
    return new RentalUnitData(
        code, type, null, livingArea == null ? null : new BigDecimal(livingArea), null, null, null);
  }

  private static RentalUnitData unit(LocalDate from, LocalDate until) {
    return new RentalUnitData("G1", UnitType.GARAGE, null, null, null, from, until);
  }

  private List<String> errors(Object data) {
    return validator.validate(data).stream()
        .map(v -> v.getPropertyPath() + ": " + v.getMessage())
        .sorted()
        .toList();
  }
}
