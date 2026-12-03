package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertySummary;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import org.hibernate.envers.Audited;

/**
 * Property (Liegenschaft, F-01) on table {@code property} from the baseline schema (B-4).
 *
 * <p>So far only the columns needed by the lookup API (#25, #62) are mapped; the remaining F-01
 * fields (landlord, bank account, …) are added together with the property maintenance (#135).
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

  @Column(name = "heating_type", length = 100)
  private String heatingType;

  @Column(name = "fuel_type", length = 100)
  private String fuelType;

  /** Percent, 50–70, default 70 (E-06, BR-07). */
  @Column(name = "heating_consumption_share", nullable = false, precision = 5, scale = 2)
  private BigDecimal heatingConsumptionShare = BigDecimal.valueOf(70);

  @Enumerated(EnumType.STRING)
  @Column(name = "base_cost_allocation_key", nullable = false, length = 10)
  private BaseCostAllocationKey baseCostAllocationKey = BaseCostAllocationKey.AGT;

  @Column(nullable = false)
  private boolean active = true;

  @Version private long version;

  protected Property() {}

  PropertySummary toSummary() {
    return new PropertySummary(
        id, name, new Address(street, houseNumber, postalCode, city), active);
  }

  HeatingSettings toHeatingSettings() {
    return new HeatingSettings(
        id, heatingConsumptionShare, baseCostAllocationKey, heatingType, fuelType);
  }
}
