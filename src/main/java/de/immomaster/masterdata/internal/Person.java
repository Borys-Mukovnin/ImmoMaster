package de.immomaster.masterdata.internal;

import de.immomaster.common.iban.IbanEncryptionConverter;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PersonSummary;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.envers.Audited;

/**
 * Person (F-04) on table {@code person}.
 *
 * <p>So far only name, address and anonymization state are mapped (lookup API, #25). Contact data,
 * IBAN (encrypted via common's converter, B-5) and identity check follow with the person
 * maintenance.
 */
@Entity
@Table(name = "person")
@Audited
public class Person {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(length = 30)
  private String salutation;

  @Column(length = 50)
  private String title;

  @Column(name = "first_name", length = 100)
  private String firstName;

  @Column(name = "last_name", nullable = false, length = 200)
  private String lastName;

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

  @Column(name = "anonymized_on")
  private LocalDate anonymizedOn;

  @Version private long version;

  protected Person() {}

  /** The decrypted IBAN in clear text, or null; masked display (3.3.1) is the caller's job. */
  String getIban() {
    return iban;
  }

  PersonSummary toSummary() {
    String displayName = joinNonBlank(title, firstName, lastName);
    String nameLine = joinNonBlank(salutation, displayName);
    Address address = new Address(street, houseNumber, postalCode, city);
    List<String> addressBlock = new ArrayList<>();
    addressBlock.add(nameLine);
    addressBlock.addAll(address.lines());
    return new PersonSummary(
        id, displayName, nameLine, address, addressBlock, anonymizedOn != null);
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
