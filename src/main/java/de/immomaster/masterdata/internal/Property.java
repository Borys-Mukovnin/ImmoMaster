package de.immomaster.masterdata.internal;

import de.immomaster.common.iban.IbanEncryptionConverter;
import de.immomaster.masterdata.Address;
import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import de.immomaster.masterdata.PropertySummary;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import org.hibernate.envers.Audited;

/** Property (Liegenschaft, F-01) on table {@code property}. */
@Entity
@Table(name = "property")
@Audited
public class Property extends MasterdataEntity {

  /** Business key, unique ignoring case. */
  @Column(nullable = false, length = 30)
  private String code;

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

  @Column(length = 300)
  private String landlord;

  @Column(length = 500)
  private String sender;

  @Column(length = 200)
  private String signatory;

  /** IBAN of the rent account, stored encrypted (spec 3.6). */
  @Convert(converter = IbanEncryptionConverter.class)
  @Column(name = "bank_account_iban", columnDefinition = "TEXT")
  private String bankAccountIban;

  @Column(name = "bank_account_bic", length = 11)
  private String bankAccountBic;

  @Column(name = "bank_name", length = 200)
  private String bankName;

  @Column(name = "heating_type", length = 100)
  private String heatingType;

  @Column(name = "fuel_type", length = 100)
  private String fuelType;

  /** Percent, 50–70 (E-06, BR-07). */
  @Column(name = "heating_consumption_share", nullable = false, precision = 5, scale = 2)
  private BigDecimal heatingConsumptionShare;

  @Enumerated(EnumType.STRING)
  @Column(name = "base_cost_allocation_key", nullable = false, length = 10)
  private BaseCostAllocationKey baseCostAllocationKey;

  @Column(nullable = false)
  private boolean active = true;

  protected Property() {}

  /** A new, active property. */
  Property(PropertyData data) {
    apply(data);
  }

  /** Takes over all editable fields; the caller has validated them. */
  final void apply(PropertyData data) {
    code = data.code();
    name = data.name();
    street = data.street();
    houseNumber = data.houseNumber();
    postalCode = data.postalCode();
    city = data.city();
    landlord = data.landlord();
    sender = data.sender();
    signatory = data.signatory();
    bankAccountIban = data.bankAccountIban();
    bankAccountBic = data.bankAccountBic();
    bankName = data.bankName();
    heatingType = data.heatingType();
    fuelType = data.fuelType();
    // Same scale as the column, so saving unchanged data is not seen as a change.
    heatingConsumptionShare = data.heatingConsumptionShare().setScale(2);
    baseCostAllocationKey = data.baseCostAllocationKey();
  }

  boolean isActive() {
    return active;
  }

  void setActive(boolean active) {
    this.active = active;
  }

  PropertySummary toSummary() {
    return new PropertySummary(
        getId(), name, new Address(street, houseNumber, postalCode, city), active);
  }

  /**
   * The row of the property list; {@code statistics} is {@code null} for a property without units.
   */
  PropertyListRow toListRow(UnitStatistics statistics) {
    UnitStatistics counted = statistics == null ? UnitStatistics.NONE : statistics;
    return new PropertyListRow(
        getId(),
        code,
        name,
        String.join(", ", new Address(street, houseNumber, postalCode, city).lines()),
        counted.units(),
        counted.livingAreaOrZero(),
        active);
  }

  HeatingSettings toHeatingSettings() {
    return new HeatingSettings(
        getId(), heatingConsumptionShare, baseCostAllocationKey, heatingType, fuelType);
  }

  /** All fields with the IBAN in clear text; masking it is the caller's job (3.3.1). */
  PropertyDetails toDetails() {
    return new PropertyDetails(
        getId(),
        new PropertyData(
            code,
            name,
            street,
            houseNumber,
            postalCode,
            city,
            landlord,
            sender,
            signatory,
            bankAccountIban,
            bankAccountBic,
            bankName,
            heatingType,
            fuelType,
            heatingConsumptionShare,
            baseCostAllocationKey),
        active,
        getVersion());
  }
}
