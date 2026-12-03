package de.immomaster.masterdata.web;

import de.immomaster.common.iban.Iban;
import de.immomaster.masterdata.PersonData;
import de.immomaster.masterdata.PersonDetails;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Comparator;
import java.util.List;
import org.springframework.validation.BindingResult;

/**
 * Person form (F-04). Dates are bound as text, so wrong input leads to a German field message and
 * everything entered stays in the form (BR-11, T-32).
 */
public class PersonForm {

  private static final DateTimeFormatter GERMAN_INPUT =
      DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT);

  /** Catches two-digit years: browsers send 06.10.85 as year 0085. */
  private static final int MIN_YEAR = 1900;

  private static final int MAX_YEAR = 2099;

  private Long version;
  private String personNumber;
  private String salutation;
  private String title;
  private String firstName;
  private String lastName;
  private String birthDate;
  private String phone;
  private String mobile;
  private String email;
  private String street;
  private String houseNumber;
  private String postalCode;
  private String city;
  private String iban;
  private String bic;
  private boolean directDebitMandate;
  private String identityVerifiedOn;
  private String identityVerifiedBy;

  /** The form of an existing person. */
  static PersonForm of(PersonDetails person) {
    PersonData data = person.data();
    PersonForm form = new PersonForm();
    form.version = person.version();
    form.personNumber = data.personNumber();
    form.salutation = data.salutation();
    form.title = data.title();
    form.firstName = data.firstName();
    form.lastName = data.lastName();
    form.birthDate = text(data.birthDate());
    form.phone = data.phone();
    form.mobile = data.mobile();
    form.email = data.email();
    form.street = data.street();
    form.houseNumber = data.houseNumber();
    form.postalCode = data.postalCode();
    form.city = data.city();
    form.iban = Iban.format(data.iban());
    form.bic = data.bic();
    form.directDebitMandate = data.directDebitMandate();
    form.identityVerifiedOn = text(data.identityVerifiedOn());
    form.identityVerifiedBy = data.identityVerifiedBy();
    return form;
  }

  /**
   * Parses and validates the fields with the constraints of {@link PersonData}; problems are added
   * to {@code binding} as field errors.
   *
   * @return the data; only usable if {@code binding} has no errors
   */
  PersonData toData(Validator validator, BindingResult binding) {
    PersonData data =
        new PersonData(
            personNumber,
            salutation,
            title,
            firstName,
            lastName,
            date("birthDate", birthDate, binding),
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
            date("identityVerifiedOn", identityVerifiedOn, binding),
            identityVerifiedBy);
    List<ConstraintViolation<PersonData>> violations =
        validator.validate(data).stream()
            .sorted(Comparator.comparing(ConstraintViolation::getMessage))
            .toList();
    for (ConstraintViolation<PersonData> violation : violations) {
      binding.rejectValue(
          violation.getPropertyPath().toString(), "invalid", violation.getMessage());
    }
    return data;
  }

  /** Browsers send a date field as 2025-10-06; without one, people type 06.10.2025. */
  private static LocalDate date(String field, String value, BindingResult binding) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String text = value.strip();
    try {
      LocalDate date =
          text.contains(".") ? LocalDate.parse(text, GERMAN_INPUT) : LocalDate.parse(text);
      if (date.getYear() >= MIN_YEAR && date.getYear() <= MAX_YEAR) {
        return date;
      }
    } catch (DateTimeParseException e) {
      // same message as for an implausible year
    }
    binding.rejectValue(field, "invalid", "Bitte ein gültiges Datum angeben, z. B. 06.10.1985.");
    return null;
  }

  private static String text(LocalDate date) {
    return date == null ? null : date.toString();
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  public String getPersonNumber() {
    return personNumber;
  }

  public void setPersonNumber(String personNumber) {
    this.personNumber = personNumber;
  }

  public String getSalutation() {
    return salutation;
  }

  public void setSalutation(String salutation) {
    this.salutation = salutation;
  }

  public String getTitle() {
    return title;
  }

  public void setTitle(String title) {
    this.title = title;
  }

  public String getFirstName() {
    return firstName;
  }

  public void setFirstName(String firstName) {
    this.firstName = firstName;
  }

  public String getLastName() {
    return lastName;
  }

  public void setLastName(String lastName) {
    this.lastName = lastName;
  }

  public String getBirthDate() {
    return birthDate;
  }

  public void setBirthDate(String birthDate) {
    this.birthDate = birthDate;
  }

  public String getPhone() {
    return phone;
  }

  public void setPhone(String phone) {
    this.phone = phone;
  }

  public String getMobile() {
    return mobile;
  }

  public void setMobile(String mobile) {
    this.mobile = mobile;
  }

  public String getEmail() {
    return email;
  }

  public void setEmail(String email) {
    this.email = email;
  }

  public String getStreet() {
    return street;
  }

  public void setStreet(String street) {
    this.street = street;
  }

  public String getHouseNumber() {
    return houseNumber;
  }

  public void setHouseNumber(String houseNumber) {
    this.houseNumber = houseNumber;
  }

  public String getPostalCode() {
    return postalCode;
  }

  public void setPostalCode(String postalCode) {
    this.postalCode = postalCode;
  }

  public String getCity() {
    return city;
  }

  public void setCity(String city) {
    this.city = city;
  }

  public String getIban() {
    return iban;
  }

  public void setIban(String iban) {
    this.iban = iban;
  }

  public String getBic() {
    return bic;
  }

  public void setBic(String bic) {
    this.bic = bic;
  }

  public boolean isDirectDebitMandate() {
    return directDebitMandate;
  }

  public void setDirectDebitMandate(boolean directDebitMandate) {
    this.directDebitMandate = directDebitMandate;
  }

  public String getIdentityVerifiedOn() {
    return identityVerifiedOn;
  }

  public void setIdentityVerifiedOn(String identityVerifiedOn) {
    this.identityVerifiedOn = identityVerifiedOn;
  }

  public String getIdentityVerifiedBy() {
    return identityVerifiedBy;
  }

  public void setIdentityVerifiedBy(String identityVerifiedBy) {
    this.identityVerifiedBy = identityVerifiedBy;
  }
}
