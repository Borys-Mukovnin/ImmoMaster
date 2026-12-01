package de.immomaster.common.iban;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class IbanTest {

  // Standard example IBANs published by banks/ECBS, not real accounts.
  private static final String DE = "DE89370400440532013000";

  @ParameterizedTest
  @ValueSource(
      strings = {
        DE,
        "de89 3704 0044 0532 0130 00",
        "GB82WEST12345698765432",
        "AT611904300234573201",
        "NL91ABNA0417164300"
      })
  @DisplayName("BR-06: accepts IBANs with correct check digits")
  void acceptsValid(String iban) {
    assertThat(Iban.isValid(iban)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "DE88370400440532013000",
        "DE8937040044053201300",
        "XX",
        "DE89-3704-0044-0532-0130-00",
        "1289370400440532013000",
        ""
      })
  @DisplayName("BR-06: rejects wrong check digits and malformed input")
  void rejectsInvalid(String iban) {
    assertThat(Iban.isValid(iban)).isFalse();
  }

  @Test
  @DisplayName("null is not a valid IBAN")
  void nullInvalid() {
    assertThat(Iban.isValid(null)).isFalse();
  }

  @Test
  @DisplayName("normalizes and formats in groups of four")
  void normalizeAndFormat() {
    assertThat(Iban.normalize(" de89 3704\t0044 ")).isEqualTo("DE8937040044");
    assertThat(Iban.format(DE)).isEqualTo("DE89 3704 0044 0532 0130 00");
    assertThat(Iban.normalize(null)).isNull();
    assertThat(Iban.format(null)).isNull();
  }

  @Test
  @DisplayName("T-26: masks as 'DE** … 1234' (country code and last four characters, spec 3.3.1)")
  void masks() {
    assertThat(Iban.mask(DE)).isEqualTo("DE** … 3000");
    assertThat(Iban.mask("de89 3704 0044 0532 0130 00")).isEqualTo("DE** … 3000");
    assertThat(Iban.mask("DE8912")).isEqualTo("******");
    assertThat(Iban.mask(null)).isNull();
  }

  record Form(@ValidIban String iban) {}

  @Test
  @DisplayName("@ValidIban rejects invalid IBANs with a German message and allows blank")
  void beanValidation() {
    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      Validator validator = factory.getValidator();
      assertThat(validator.validate(new Form(DE))).isEmpty();
      assertThat(validator.validate(new Form(null))).isEmpty();
      assertThat(validator.validate(new Form(" "))).isEmpty();
      assertThat(validator.validate(new Form("DE00123")))
          .singleElement()
          .extracting(v -> v.getMessage())
          .isEqualTo("Bitte eine gültige IBAN angeben");
    }
  }
}
