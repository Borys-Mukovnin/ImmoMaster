package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Field rules of a person (F-04, BR-06, BR-11). */
class PersonDataTest {

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void createValidator() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void closeValidator() {
    factory.close();
  }

  @Test
  @DisplayName("F-04: only the last name is required")
  void onlyLastNameRequired() {
    assertThat(messages(person("Mieter4", null, null, null, null))).isEmpty();
    assertThat(messages(person("  ", null, null, null, null)))
        .containsExactly("Bitte einen Nachnamen angeben.");
  }

  @Test
  @DisplayName("BR-06: an IBAN with a wrong check digit is rejected and stays as typed")
  void invalidIban() {
    PersonData data = person("Mieter4", null, " DE88 3704 0044 0532 0130 00 ", null, null);

    assertThat(messages(data)).containsExactly("Bitte eine gültige IBAN angeben");
    assertThat(data.iban()).isEqualTo("DE88 3704 0044 0532 0130 00");
  }

  @Test
  @DisplayName("BR-06: a valid IBAN and BIC are normalized")
  void normalizesBankData() {
    PersonData data = person("Mieter4", null, "de89 3704 0044 0532 0130 00", "cobadeff xxx", null);

    assertThat(messages(data)).isEmpty();
    assertThat(data.iban()).isEqualTo("DE89370400440532013000");
    assertThat(data.bic()).isEqualTo("COBADEFFXXX");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"mieter", "mieter@", "@example.org", "mieter@localhost", "a b@example.org"})
  @DisplayName("BR-11: an implausible e-mail address is rejected")
  void invalidEmail(String email) {
    assertThat(messages(person("Mieter4", email, null, null, null)))
        .containsExactly("Bitte eine gültige E-Mail-Adresse angeben, z. B. name@beispiel.de.");
  }

  @ParameterizedTest
  @ValueSource(strings = {"mieter4@example.org", "m.ieter+4@mail.example.org"})
  @DisplayName("BR-11: usual e-mail addresses are accepted")
  void validEmail(String email) {
    assertThat(messages(person("Mieter4", email, null, null, null))).isEmpty();
  }

  @ParameterizedTest
  @CsvSource({"P|1, false", "P;1, false", "P-1, true", "0815, true"})
  @DisplayName("F-83: the person number has no separators of the CSV import")
  void personNumber(String number, boolean valid) {
    assertThat(messages(person("Mieter4", null, null, null, number)).isEmpty()).isEqualTo(valid);
  }

  @Test
  @DisplayName("F-82: numbers of anonymized persons are reserved, whatever the case")
  void reservedPersonNumber() {
    assertThat(messages(person("Mieter4", null, null, null, "anonym-12")))
        .containsExactly("Nummern mit „ANONYM-“ sind für anonymisierte Personen reserviert.");
    assertThat(messages(person("Mieter4", null, null, null, "M-ANONYM-12"))).isEmpty();
  }

  @Test
  @DisplayName("BR-11: birth date and identity check are not in the future")
  void datesNotInFuture() {
    LocalDate future = LocalDate.now().plusDays(2);
    PersonData data =
        new PersonData(
            null, null, null, null, "Mieter4", future, null, null, null, null, null, null, null,
            null, null, false, future, null);

    assertThat(messages(data)).hasSize(2).allMatch(m -> m.endsWith("nicht in der Zukunft liegen."));
  }

  @ParameterizedTest
  @CsvSource({"frau, Frau", "HERR, Herr", "Firma, Firma"})
  @DisplayName("F-04: the known salutations get their usual spelling")
  void normalizesSalutation(String typed, String stored) {
    PersonData data =
        new PersonData(
            null, typed, null, null, "Mieter4", null, null, null, null, null, null, null, null,
            null, null, false, null, null);

    assertThat(data.salutation()).isEqualTo(stored);
  }

  @Test
  @DisplayName("E-12: there is no field for the number of an ID card")
  void noIdCardNumber() {
    assertThat(Arrays.stream(PersonData.class.getRecordComponents()).map(c -> c.getName()))
        .filteredOn(name -> name.startsWith("id"))
        .containsExactly("identityVerifiedOn", "identityVerifiedBy");
  }

  @Test
  @DisplayName("3.7: the text form contains no personal data")
  void textWithoutPersonalData() {
    assertThat(person("Mieter4", "m@example.org", null, null, "P-1"))
        .hasToString("PersonData[personNumber=P-1]");
  }

  private static List<String> messages(PersonData data) {
    return validator.validate(data).stream().map(v -> v.getMessage()).toList();
  }

  private static PersonData person(
      String lastName, String email, String iban, String bic, String personNumber) {
    return new PersonData(
        personNumber,
        null,
        null,
        null,
        lastName,
        null,
        null,
        null,
        email,
        null,
        null,
        null,
        null,
        iban,
        bic,
        false,
        null,
        null);
  }
}
