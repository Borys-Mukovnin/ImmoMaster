package de.immomaster.masterdata;

import de.immomaster.common.iban.Iban;
import de.immomaster.common.iban.ValidIban;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.Locale;

/**
 * The editable fields of a person (F-04). The constraints carry German field messages (BR-11), so
 * the form and the CSV import (F-83) check the same rules with a {@code Validator}.
 *
 * <p>Texts are stripped and blank ones become {@code null}. There is deliberately no field for the
 * number of an ID card, only who verified the identity and when (E-12).
 *
 * @param personNumber unique business key (Personennummer), ignoring case. {@code null} generates
 *     one for a new person and keeps the current one of an existing person. "ANONYM-" is reserved
 *     for anonymized persons, so the deletion run never finds its placeholder taken (F-82)
 * @param salutation "Frau" or "Herr"; any other text, or {@code null}, leads to a neutral letter
 *     salutation
 * @param title academic title, e.g. "Dr.", optional
 * @param firstName first name, optional
 * @param lastName last name
 * @param birthDate date of birth, optional, not in the future
 * @param phone phone number, optional
 * @param mobile mobile number, optional
 * @param email e-mail address, optional
 * @param street street without house number, optional. The address is the current one, so after
 *     moving out the new one
 * @param houseNumber house number, optional
 * @param postalCode postal code, optional
 * @param city city, optional
 * @param iban IBAN, optional, valid check digits (BR-06)
 * @param bic BIC, optional
 * @param directDebitMandate whether there is a direct-debit mandate
 * @param identityVerifiedOn when the identity was verified, optional, not in the future
 * @param identityVerifiedBy who verified the identity, optional
 */
public record PersonData(
    @Size(max = 30, message = "Die Personennummer darf höchstens 30 Zeichen lang sein.")
        @Pattern(
            regexp = "[^|;]*",
            message = "Die Personennummer darf kein „|“ und kein „;“ enthalten.")
        @Pattern(
            regexp = "(?i)(?!ANONYM-).*",
            message = "Nummern mit „ANONYM-“ sind für anonymisierte Personen reserviert.")
        String personNumber,
    @Size(max = 30, message = "Die Anrede darf höchstens 30 Zeichen lang sein.") String salutation,
    @Size(max = 50, message = "Der Titel darf höchstens 50 Zeichen lang sein.") String title,
    @Size(max = 100, message = "Der Vorname darf höchstens 100 Zeichen lang sein.")
        String firstName,
    @NotNull(message = "Bitte einen Nachnamen angeben.")
        @Size(max = 200, message = "Der Nachname darf höchstens 200 Zeichen lang sein.")
        String lastName,
    @PastOrPresent(message = "Das Geburtsdatum darf nicht in der Zukunft liegen.")
        LocalDate birthDate,
    @Size(max = 50, message = "Die Telefonnummer darf höchstens 50 Zeichen lang sein.")
        String phone,
    @Size(max = 50, message = "Die Mobilnummer darf höchstens 50 Zeichen lang sein.") String mobile,
    @Size(max = 254, message = "Die E-Mail-Adresse darf höchstens 254 Zeichen lang sein.")
        @Email(
            regexp = ".+@.+\\.[^.]{2,}",
            message = "Bitte eine gültige E-Mail-Adresse angeben, z. B. name@beispiel.de.")
        String email,
    @Size(max = 200, message = "Die Straße darf höchstens 200 Zeichen lang sein.") String street,
    @Size(max = 20, message = "Die Hausnummer darf höchstens 20 Zeichen lang sein.")
        String houseNumber,
    @Size(max = 10, message = "Die Postleitzahl darf höchstens 10 Zeichen lang sein.")
        String postalCode,
    @Size(max = 100, message = "Der Ort darf höchstens 100 Zeichen lang sein.") String city,
    @ValidIban String iban,
    @Pattern(
            regexp = "[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?",
            message = "Bitte eine gültige BIC mit 8 oder 11 Zeichen angeben.")
        String bic,
    boolean directDebitMandate,
    @PastOrPresent(message = "Das Datum der Identitätsprüfung darf nicht in der Zukunft liegen.")
        LocalDate identityVerifiedOn,
    @Size(max = 100, message = "„Geprüft durch“ darf höchstens 100 Zeichen lang sein.")
        String identityVerifiedBy) {

  /** Cleans the texts. */
  public PersonData {
    personNumber = clean(personNumber);
    salutation = clean(salutation);
    // "frau" from a CSV file would otherwise be printed like that in the address block.
    if ("Frau".equalsIgnoreCase(salutation)) {
      salutation = "Frau";
    } else if ("Herr".equalsIgnoreCase(salutation)) {
      salutation = "Herr";
    }
    title = clean(title);
    firstName = clean(firstName);
    lastName = clean(lastName);
    phone = clean(phone);
    mobile = clean(mobile);
    email = clean(email);
    street = clean(street);
    houseNumber = clean(houseNumber);
    postalCode = clean(postalCode);
    city = clean(city);
    // An invalid IBAN stays as typed, so the form can show it again.
    iban = Iban.isValid(iban) ? Iban.normalize(iban) : clean(iban);
    bic = clean(bic);
    if (bic != null) {
      bic = bic.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
    }
    identityVerifiedBy = clean(identityVerifiedBy);
  }

  /** The same data with the IBAN masked, for users who must not see it (3.3.1). */
  public PersonData withMaskedIban() {
    return new PersonData(
        personNumber,
        salutation,
        title,
        firstName,
        lastName,
        birthDate,
        phone,
        mobile,
        email,
        street,
        houseNumber,
        postalCode,
        city,
        Iban.mask(iban),
        bic,
        directDebitMandate,
        identityVerifiedOn,
        identityVerifiedBy);
  }

  /** Only the person number, so personal data can't end up in a log by accident (3.7). */
  @Override
  public String toString() {
    return "PersonData[personNumber=" + personNumber + "]";
  }

  private static String clean(String value) {
    return value == null || value.isBlank() ? null : value.strip();
  }
}
