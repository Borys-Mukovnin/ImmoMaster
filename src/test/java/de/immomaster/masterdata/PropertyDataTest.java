package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Field rules of a property, as the form and the CSV import check them (F-01, BR-11). */
class PropertyDataTest {

  private static final String IBAN = "DE89370400440532013000";

  private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

  @Test
  @DisplayName("E-06: consumption share defaults to 70 % and the base-cost key to AGT")
  void defaults() {
    PropertyData data = data("FI31", null, null, null, null);

    assertThat(data.heatingConsumptionShare()).isEqualByComparingTo("70");
    assertThat(data.baseCostAllocationKey()).isEqualTo(BaseCostAllocationKey.AGT);
    assertThat(validator.validate(data)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"50", "50.00", "62.5", "70"})
  @DisplayName("BR-07: a consumption share of 50 to 70 % is accepted")
  void validShare(String share) {
    assertThat(validator.validate(data("FI31", null, null, new BigDecimal(share), null))).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"49.99", "70.01", "75", "0", "-60"})
  @DisplayName("BR-07/T-08: a consumption share outside 50 to 70 % is rejected at the field")
  void invalidShare(String share) {
    assertThat(errors(data("FI31", null, null, new BigDecimal(share), null)))
        .containsExactly(
            "heatingConsumptionShare: Der Verbrauchsanteil der Heizkosten muss zwischen 50 und"
                + " 70 % liegen.");
  }

  @Test
  @DisplayName("BR-07: more than 2 decimals are rejected instead of rounded silently")
  void shareDecimals() {
    assertThat(errors(data("FI31", null, null, new BigDecimal("66.666"), null)))
        .containsExactly(
            "heatingConsumptionShare: Der Verbrauchsanteil darf höchstens 2 Nachkommastellen"
                + " haben.");
  }

  @Test
  @DisplayName("BR-06: wrong IBAN check digits are rejected and the input is kept for the form")
  void invalidIban() {
    PropertyData data = data("FI31", "DE88 3704 0044 0532 0130 00", null, null, null);

    assertThat(errors(data)).containsExactly("bankAccountIban: Bitte eine gültige IBAN angeben");
    assertThat(data.bankAccountIban()).isEqualTo("DE88 3704 0044 0532 0130 00");
  }

  @Test
  @DisplayName("F-01: texts are stripped, IBAN and BIC normalized, blank texts become empty fields")
  void cleansInput() {
    PropertyData data =
        data("  FI31 ", "de89 3704 0044 0532 0130 00", " cobadeff xxx ", null, "   ");

    assertThat(data.code()).isEqualTo("FI31");
    assertThat(data.bankAccountIban()).isEqualTo(IBAN);
    assertThat(data.bankAccountBic()).isEqualTo("COBADEFFXXX");
    assertThat(data.landlord()).isNull();
    assertThat(validator.validate(data)).isEmpty();
  }

  @Test
  @DisplayName("BR-11: every missing required field gets its own German message")
  void requiredFields() {
    PropertyData empty =
        new PropertyData(
            " ", null, "", null, null, null, null, null, null, null, null, null, null, null, null,
            null);

    assertThat(errors(empty))
        .containsExactly(
            "city: Bitte den Ort angeben.",
            "code: Bitte ein Kürzel angeben.",
            "houseNumber: Bitte die Hausnummer angeben.",
            "name: Bitte eine Bezeichnung angeben.",
            "postalCode: Bitte die Postleitzahl angeben.",
            "street: Bitte die Straße angeben.");
  }

  @Test
  @DisplayName("BR-11: code length and BIC format are checked")
  void lengthAndBic() {
    assertThat(errors(data("X".repeat(31), null, "COBA", null, null)))
        .containsExactly(
            "bankAccountBic: Bitte eine gültige BIC mit 8 oder 11 Zeichen angeben.",
            "code: Das Kürzel darf höchstens 30 Zeichen lang sein.");
  }

  private List<String> errors(PropertyData data) {
    return validator.validate(data).stream().map(PropertyDataTest::text).sorted().toList();
  }

  private static String text(ConstraintViolation<PropertyData> violation) {
    return violation.getPropertyPath() + ": " + violation.getMessage();
  }

  private static PropertyData data(
      String code, String iban, String bic, BigDecimal share, String landlord) {
    return new PropertyData(
        code,
        "Haus",
        "Teststraße",
        "1",
        "42651",
        "Solingen",
        landlord,
        null,
        null,
        iban,
        bic,
        null,
        null,
        null,
        share,
        null);
  }
}
