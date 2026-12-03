package de.immomaster.masterdata.internal;

import de.immomaster.common.iban.IbanEncryptionConverter;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonDetails;
import de.immomaster.masterdata.PersonSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.envers.Audited;

/** Person (F-04) on table {@code person}. */
@Entity
@Table(name = "person")
@Audited
public class Person extends MasterdataEntity {

  /** Business key, unique ignoring case. */
  @Column(name = "person_number", nullable = false, length = 30)
  private String personNumber;

  @Column(length = 30)
  private String salutation;

  @Column(length = 50)
  private String title;

  @Column(name = "first_name", length = 100)
  private String firstName;

  @Column(name = "last_name", nullable = false, length = 200)
  private String lastName;

  @Column(name = "birth_date")
  private LocalDate birthDate;

  @Column(length = 50)
  private String phone;

  @Column(length = 50)
  private String mobile;

  @Column(length = 254)
  private String email;

  @Column(length = 200)
  private String street;

  @Column(name = "house_number", length = 20)
  private String houseNumber;

  @Column(name = "postal_code", length = 10)
  private String postalCode;

  @Column(length = 100)
  private String city;

  /** IBAN for direct debit and payment matching (F-04, F-21), stored encrypted (B-5, spec 3.6). */
  @Convert(converter = IbanEncryptionConverter.class)
  @Column(columnDefinition = "TEXT")
  private String iban;

  @Column(length = 11)
  private String bic;

  @Column(name = "direct_debit_mandate", nullable = false)
  private boolean directDebitMandate;

  @Column(name = "identity_verified_on")
  private LocalDate identityVerifiedOn;

  @Column(name = "identity_verified_by", length = 100)
  private String identityVerifiedBy;

  @Column(name = "anonymized_on")
  private LocalDate anonymizedOn;

  /** Last name of an anonymized person; the column is NOT NULL. */
  static final String ANONYMIZED_NAME = "Anonymisiert";

  protected Person() {}

  /** A new person; {@code personNumber} is used if the data has none. */
  Person(PersonData data, String personNumber) {
    this.personNumber = personNumber;
    apply(data);
  }

  /**
   * Takes over all editable fields; the caller has validated them. Without a person number in the
   * data, the current one stays.
   */
  final void apply(PersonData data) {
    if (data.personNumber() != null) {
      personNumber = data.personNumber();
    }
    salutation = data.salutation();
    title = data.title();
    firstName = data.firstName();
    lastName = data.lastName();
    birthDate = data.birthDate();
    phone = data.phone();
    mobile = data.mobile();
    email = data.email();
    street = data.street();
    houseNumber = data.houseNumber();
    postalCode = data.postalCode();
    city = data.city();
    iban = data.iban();
    bic = data.bic();
    directDebitMandate = data.directDebitMandate();
    identityVerifiedOn = data.identityVerifiedOn();
    identityVerifiedBy = data.identityVerifiedBy();
  }

  /**
   * Removes all personal data (F-82). A new personal field must be added here and in {@link
   * PersonRepository#anonymizeHistory}.
   */
  void anonymize(LocalDate date) {
    personNumber = anonymizedNumber(getId());
    salutation = null;
    title = null;
    firstName = null;
    lastName = ANONYMIZED_NAME;
    birthDate = null;
    phone = null;
    mobile = null;
    email = null;
    street = null;
    houseNumber = null;
    postalCode = null;
    city = null;
    iban = null;
    bic = null;
    directDebitMandate = false;
    identityVerifiedOn = null;
    identityVerifiedBy = null;
    anonymizedOn = date;
  }

  /** The old number could lead back to the person, e.g. through import files. */
  static String anonymizedNumber(long id) {
    return "ANONYM-" + id;
  }

  String getPersonNumber() {
    return personNumber;
  }

  String getSalutation() {
    return salutation;
  }

  /** The decrypted IBAN in clear text, or null; masked display (3.3.1) is the caller's job. */
  String getIban() {
    return iban;
  }

  boolean isAnonymized() {
    return anonymizedOn != null;
  }

  /** Title, first and last name, e.g. "Dr. Cécile Mieter14a". */
  String displayName() {
    return joinNonBlank(title, firstName, lastName);
  }

  /** Salutation and display name for an address block, e.g. "Frau Cécile Mieter14a". */
  String nameLine() {
    return joinNonBlank(salutation, displayName());
  }

  /** Title and last name for a letter salutation, e.g. "Dr. Mieter14a". */
  String titleAndLastName() {
    return joinNonBlank(title, lastName);
  }

  Address address() {
    return new Address(street, houseNumber, postalCode, city);
  }

  PersonSummary toSummary() {
    Address address = address();
    List<String> addressBlock = new ArrayList<>();
    addressBlock.add(nameLine());
    addressBlock.addAll(address.lines());
    return new PersonSummary(
        getId(), displayName(), nameLine(), address, addressBlock, isAnonymized());
  }

  PersonListRow toListRow() {
    return new PersonListRow(
        getId(),
        personNumber,
        firstName == null ? lastName : lastName + ", " + firstName,
        city,
        phone != null ? phone : mobile,
        email,
        isAnonymized());
  }

  /** All fields with the IBAN in clear text; masking it is the caller's job (3.3.1). */
  PersonDetails toDetails() {
    return new PersonDetails(
        getId(),
        new PersonData(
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
            iban,
            bic,
            directDebitMandate,
            identityVerifiedOn,
            identityVerifiedBy),
        anonymizedOn,
        getVersion());
  }

  private static String joinNonBlank(String... parts) {
    StringBuilder result = new StringBuilder();
    for (String part : parts) {
      if (part != null && !part.isBlank()) {
        if (!result.isEmpty()) {
          result.append(' ');
        }
        result.append(part.strip());
      }
    }
    return result.toString();
  }
}
