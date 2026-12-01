package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.PropertySummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.envers.Audited;

/**
 * Property (Liegenschaft, F-01) on table {@code property} from the baseline schema (B-4).
 *
 * <p>So far only the columns needed by the lookup API (#25) are mapped; the remaining F-01 fields
 * (landlord, bank account, heating, …) are added together with the property maintenance.
 */
@Entity
@Table(name = "property")
@Audited
public class Property {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, length = 200)
  private String name;

  @Column(nullable = false, length = 200)
  private String street;

  @Column(name = "house_number", nullable = false, length = 20)
  private String houseNumber;

  @Column(name = "postal_code", nullable = false, length = 10)
  private String postalCode;

  @Column(nullable = false, length = 100)
  private String city;

  @Column(nullable = false)
  private boolean active = true;

  @Version private long version;

  protected Property() {}

  PropertySummary toSummary() {
    return new PropertySummary(
        id, name, new Address(street, houseNumber, postalCode, city), active);
  }
}
