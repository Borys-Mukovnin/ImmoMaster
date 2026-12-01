package de.immomaster.masterdata.internal;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
class PropertyServiceImpl implements PropertyService {

  private final PropertyRepository properties;

  PropertyServiceImpl(PropertyRepository properties) {
    this.properties = properties;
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
}
