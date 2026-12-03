package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class PropertyServiceImpl implements PropertyService {

  private final PropertyRepository properties;
  private final RentalUnitRepository units;

  PropertyServiceImpl(PropertyRepository properties, RentalUnitRepository units) {
    this.properties = properties;
    this.units = units;
  }

  @Override
  public Optional<PropertySummary> findById(long propertyId) {
    return properties.findById(propertyId).map(Property::toSummary);
  }

  @Override
  public List<PropertySummary> findAll() {
    return properties.findAllByOrderByNameAscIdAsc().stream().map(Property::toSummary).toList();
  }

  @Override
  public List<PropertySummary> findActive() {
    return properties.findByActiveTrueOrderByNameAscIdAsc().stream()
        .map(Property::toSummary)
        .toList();
  }

  @Override
  public Optional<HeatingSettings> heatingSettings(long propertyId) {
    return properties.findById(propertyId).map(Property::toHeatingSettings);
  }

  @Override
  public BigDecimal totalLivingArea(long propertyId) {
    return Objects.requireNonNullElse(units.sumLivingArea(propertyId), BigDecimal.ZERO);
  }

  @Override
  public BigDecimal totalLivingArea(long propertyId, LocalDate referenceDate) {
    Objects.requireNonNull(referenceDate, "referenceDate");
    return Objects.requireNonNullElse(
        units.sumLivingAreaRentableOn(propertyId, referenceDate), BigDecimal.ZERO);
  }
}
