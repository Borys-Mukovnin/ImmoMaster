package de.immomaster.masterdata.web;

import de.immomaster.common.iban.Iban;
import de.immomaster.masterdata.BaseCostAllocationKey;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import jakarta.validation.Validator;
import org.springframework.validation.BindingResult;

/**
 * Property form (F-01). Numbers and choices are bound as text, so wrong input leads to a German
 * field message and everything entered stays in the form (BR-11).
 */
public class PropertyForm {

  private Long version;
  private String code;
  private String name;
  private String street;
  private String houseNumber;
  private String postalCode;
  private String city;
  private String landlord;
  private String sender;
  private String signatory;
  private String bankAccountIban;
  private String bankAccountBic;
  private String bankName;
  private String heatingType;
  private String fuelType;
  private String heatingConsumptionShare;
  private String baseCostAllocationKey;

  /** The form of a new property with the defaults of E-06. */
  static PropertyForm empty() {
    PropertyForm form = new PropertyForm();
    form.heatingConsumptionShare = FormValues.text(PropertyData.DEFAULT_CONSUMPTION_SHARE);
    form.baseCostAllocationKey = BaseCostAllocationKey.AGT.name();
    return form;
  }

  /** The form of an existing property. */
  static PropertyForm of(PropertyDetails property) {
    PropertyData data = property.data();
    PropertyForm form = new PropertyForm();
    form.version = property.version();
    form.code = data.code();
    form.name = data.name();
    form.street = data.street();
    form.houseNumber = data.houseNumber();
    form.postalCode = data.postalCode();
    form.city = data.city();
    form.landlord = data.landlord();
    form.sender = data.sender();
    form.signatory = data.signatory();
    form.bankAccountIban = Iban.format(data.bankAccountIban());
    form.bankAccountBic = data.bankAccountBic();
    form.bankName = data.bankName();
    form.heatingType = data.heatingType();
    form.fuelType = data.fuelType();
    form.heatingConsumptionShare = FormValues.text(data.heatingConsumptionShare());
    form.baseCostAllocationKey = data.baseCostAllocationKey().name();
    return form;
  }

  /**
   * Parses and validates the fields with the constraints of {@link PropertyData}; problems are
   * added to {@code binding} as field errors.
   *
   * @return the data; only usable if {@code binding} has no errors
   */
  PropertyData toData(Validator validator, BindingResult binding) {
    PropertyData data =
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
            FormValues.decimal("heatingConsumptionShare", heatingConsumptionShare, "70", binding),
            allocationKey(binding));
    FormValues.validate(data, validator, binding);
    return data;
  }

  /** Empty means the default AGT (E-06); anything else must be one of the keys. */
  private BaseCostAllocationKey allocationKey(BindingResult binding) {
    if (baseCostAllocationKey == null || baseCostAllocationKey.isBlank()) {
      return null;
    }
    for (BaseCostAllocationKey key : BaseCostAllocationKey.values()) {
      if (key.name().equals(baseCostAllocationKey)) {
        return key;
      }
    }
    binding.rejectValue(
        "baseCostAllocationKey", "invalid", "Bitte einen Schlüssel aus der Liste auswählen.");
    return null;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(Long version) {
    this.version = version;
  }

  public String getCode() {
    return code;
  }

  public void setCode(String code) {
    this.code = code;
  }

  public String getName() {
    return name;
  }

  public void setName(String name) {
    this.name = name;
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

  public String getLandlord() {
    return landlord;
  }

  public void setLandlord(String landlord) {
    this.landlord = landlord;
  }

  public String getSender() {
    return sender;
  }

  public void setSender(String sender) {
    this.sender = sender;
  }

  public String getSignatory() {
    return signatory;
  }

  public void setSignatory(String signatory) {
    this.signatory = signatory;
  }

  public String getBankAccountIban() {
    return bankAccountIban;
  }

  public void setBankAccountIban(String bankAccountIban) {
    this.bankAccountIban = bankAccountIban;
  }

  public String getBankAccountBic() {
    return bankAccountBic;
  }

  public void setBankAccountBic(String bankAccountBic) {
    this.bankAccountBic = bankAccountBic;
  }

  public String getBankName() {
    return bankName;
  }

  public void setBankName(String bankName) {
    this.bankName = bankName;
  }

  public String getHeatingType() {
    return heatingType;
  }

  public void setHeatingType(String heatingType) {
    this.heatingType = heatingType;
  }

  public String getFuelType() {
    return fuelType;
  }

  public void setFuelType(String fuelType) {
    this.fuelType = fuelType;
  }

  public String getHeatingConsumptionShare() {
    return heatingConsumptionShare;
  }

  public void setHeatingConsumptionShare(String heatingConsumptionShare) {
    this.heatingConsumptionShare = heatingConsumptionShare;
  }

  public String getBaseCostAllocationKey() {
    return baseCostAllocationKey;
  }

  public void setBaseCostAllocationKey(String baseCostAllocationKey) {
    this.baseCostAllocationKey = baseCostAllocationKey;
  }
}
