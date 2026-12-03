package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.RentalUnitData;
import de.immomaster.masterdata.RentalUnitDetails;
import de.immomaster.masterdata.RentalUnitSummary;
import de.immomaster.masterdata.UnitBlockDetails;
import de.immomaster.masterdata.UnitBlockSummary;
import de.immomaster.masterdata.UnitType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.envers.Audited;

/**
 * Rental unit (Mieteinheit, F-02) on table {@code rental_unit}. The property is referenced by ID
 * only; blocks live in {@link UnitBlock} and are loaded per batch, which keeps the entity free of
 * collection mappings.
 */
@Entity
@Table(name = "rental_unit")
@Audited
public class RentalUnit extends MasterdataEntity {

  @Column(name = "property_id", nullable = false, updatable = false)
  private Long propertyId;

  @Column(nullable = false, length = 30)
  private String code;

  @Enumerated(EnumType.STRING)
  @Column(name = "unit_type", nullable = false, length = 20)
  private UnitType unitType;

  @Column(length = 200)
  private String location;

  @Column(name = "living_area", precision = 10, scale = 2)
  private BigDecimal livingArea;

  @Column(name = "meter_numbers", length = 500)
  private String meterNumbers;

  @Column(name = "rentable_from")
  private LocalDate rentableFrom;

  @Column(name = "rentable_until")
  private LocalDate rentableUntil;

  protected RentalUnit() {}

  RentalUnit(Long propertyId, RentalUnitData data) {
    this.propertyId = propertyId;
    apply(data);
  }

  /** Takes over all editable fields; the caller has validated them. */
  final void apply(RentalUnitData data) {
    code = data.code();
    unitType = data.unitType();
    location = data.location();
    // Same scale as the column, so saving unchanged data is not seen as a change.
    livingArea = data.livingArea() == null ? null : data.livingArea().setScale(2);
    meterNumbers = data.meterNumbers();
    rentableFrom = data.rentableFrom();
    rentableUntil = data.rentableUntil();
  }

  Long getPropertyId() {
    return propertyId;
  }

  UnitType getUnitType() {
    return unitType;
  }

  /** The row of the list across properties. */
  RentalUnitListRow toListRow(Property property) {
    return new RentalUnitListRow(
        getId(),
        propertyId,
        property.toSummary().name(),
        code,
        unitType,
        location,
        livingArea,
        rentableFrom,
        rentableUntil);
  }

  RentalUnitSummary toSummary(List<UnitBlockSummary> blocks) {
    return new RentalUnitSummary(
        getId(),
        propertyId,
        code,
        unitType,
        location,
        livingArea,
        rentableFrom,
        rentableUntil,
        blocks);
  }

  RentalUnitDetails toDetails(List<UnitBlockDetails> blocks) {
    return new RentalUnitDetails(
        getId(),
        propertyId,
        new RentalUnitData(
            code, unitType, location, livingArea, meterNumbers, rentableFrom, rentableUntil),
        blocks,
        getVersion());
  }
}
