package de.immomaster.masterdata.web;

import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitDetails;
import de.immomaster.masterdata.UnitType;
import jakarta.validation.Validator;
import org.springframework.validation.BindingResult;

/**
 * Rental unit form (F-02). Numbers, dates and the type are bound as text, so wrong input leads to a
 * German field message and everything entered stays in the form (BR-11).
 */
public class RentalUnitForm {

  private static final String DATE_EXAMPLE = "01.04.2026";

  private Long version;
  private String code;
  private String unitType;
  private String location;
  private String livingArea;
  private String meterNumbers;
  private String rentableFrom;
  private String rentableUntil;

  /** The form of an existing unit. */
  static RentalUnitForm of(RentalUnitDetails unit) {
    RentalUnitData data = unit.data();
    RentalUnitForm form = new RentalUnitForm();
    form.version = unit.version();
    form.code = data.code();
    form.unitType = data.unitType().name();
    form.location = data.location();
    form.livingArea = FormValues.text(data.livingArea());
    form.meterNumbers = data.meterNumbers();
    form.rentableFrom = FormValues.text(data.rentableFrom());
    form.rentableUntil = FormValues.text(data.rentableUntil());
    return form;
  }

  /**
   * Parses and validates the fields with the constraints of {@link RentalUnitData}; problems are
   * added to {@code binding} as field errors.
   *
   * @return the data; only usable if {@code binding} has no errors
   */
  RentalUnitData toData(Validator validator, BindingResult binding) {
    RentalUnitData data =
        new RentalUnitData(
            code,
            type(),
            location,
            FormValues.decimal("livingArea", livingArea, "65,50", binding),
            meterNumbers,
            FormValues.date("rentableFrom", rentableFrom, DATE_EXAMPLE, binding),
            FormValues.date("rentableUntil", rentableUntil, DATE_EXAMPLE, binding));
    FormValues.validate(data, validator, binding);
    return data;
  }

  /** An unknown value counts as missing, which the validation reports. */
  private UnitType type() {
    for (UnitType type : UnitType.values()) {
      if (type.name().equals(unitType)) {
        return type;
      }
    }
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

  public String getUnitType() {
    return unitType;
  }

  public void setUnitType(String unitType) {
    this.unitType = unitType;
  }

  public String getLocation() {
    return location;
  }

  public void setLocation(String location) {
    this.location = location;
  }

  public String getLivingArea() {
    return livingArea;
  }

  public void setLivingArea(String livingArea) {
    this.livingArea = livingArea;
  }

  public String getMeterNumbers() {
    return meterNumbers;
  }

  public void setMeterNumbers(String meterNumbers) {
    this.meterNumbers = meterNumbers;
  }

  public String getRentableFrom() {
    return rentableFrom;
  }

  public void setRentableFrom(String rentableFrom) {
    this.rentableFrom = rentableFrom;
  }

  public String getRentableUntil() {
    return rentableUntil;
  }

  public void setRentableUntil(String rentableUntil) {
    this.rentableUntil = rentableUntil;
  }
}
