package de.immomaster.masterdata.internal;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.security.Role;
import de.immomaster.masterdata.HeatingSettings;
import de.immomaster.masterdata.PropertyChangedEvent;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyDetails;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

/** Property lookups and maintenance (F-01). See {@link PropertyService} for the rules. */
@Service
@Validated
@Transactional(readOnly = true)
class PropertyServiceImpl implements PropertyService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  /** Who may see the IBAN in clear text (3.3.1). */
  private static final Set<String> IBAN_AUTHORITIES =
      Set.of(Role.ADMIN.authority(), Role.CLERK.authority());

  private final PropertyRepository properties;
  private final RentalUnitRepository units;
  private final ApplicationEventPublisher events;

  PropertyServiceImpl(
      PropertyRepository properties, RentalUnitRepository units, ApplicationEventPublisher events) {
    this.properties = properties;
    this.units = units;
    this.events = events;
  }

  @Override
  public Optional<PropertySummary> findById(long propertyId) {
    return properties.findById(propertyId).map(Property::toSummary);
  }

  @Override
  public Optional<PropertySummary> findByCode(String code) {
    if (code == null || code.isBlank()) {
      return Optional.empty();
    }
    return properties.findByCode(code.strip()).map(Property::toSummary);
  }

  @Override
  public Optional<PropertyDetails> findDetails(long propertyId) {
    Optional<PropertyDetails> details = properties.findById(propertyId).map(Property::toDetails);
    return maySeeIban()
        ? details
        : details.map(
            d -> new PropertyDetails(d.id(), d.data().withMaskedIban(), d.active(), d.version()));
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

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long create(PropertyData data) {
    requireFreeCode(data.code(), null);
    Property property = new Property(data);
    save(property);
    events.publishEvent(new PropertyChangedEvent(property.getId()));
    return property.getId();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void update(long propertyId, PropertyData data, long expectedVersion) {
    Property property = load(propertyId, expectedVersion);
    requireFreeCode(data.code(), propertyId);
    property.apply(data);
    save(property);
    events.publishEvent(new PropertyChangedEvent(propertyId));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void setActive(long propertyId, boolean active, long expectedVersion) {
    Property property = load(propertyId, expectedVersion);
    if (property.isActive() == active) {
      return;
    }
    property.setActive(active);
    events.publishEvent(new PropertyChangedEvent(propertyId));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void delete(long propertyId, long expectedVersion) {
    Property property = load(propertyId, expectedVersion);
    try {
      properties.delete(property);
      properties.flush();
    } catch (DataIntegrityViolationException e) {
      // Units, costs and settlement periods reference the property. Costs and settlement are higher
      // modules, so their foreign keys answer the question instead of a call.
      throw new BusinessException(
          "Die Liegenschaft hat noch Mieteinheiten, Kosten oder Abrechnungen und kann nicht"
              + " gelöscht werden. Bitte deaktivieren Sie sie stattdessen.",
          e);
    }
    events.publishEvent(new PropertyChangedEvent(propertyId));
  }

  private Property load(long propertyId, long expectedVersion) {
    Property property =
        properties
            .findById(propertyId)
            .orElseThrow(() -> new BusinessException("Die Liegenschaft wurde nicht gefunden."));
    if (property.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException(
          "property " + propertyId + " was changed meanwhile");
    }
    return property;
  }

  private void requireFreeCode(String code, Long ownId) {
    properties
        .findByCode(code)
        .filter(other -> !other.getId().equals(ownId))
        .ifPresent(other -> {
          throw codeTaken(code, null);
        });
  }

  private void save(Property property) {
    try {
      properties.saveAndFlush(property);
    } catch (DataIntegrityViolationException e) {
      if (String.valueOf(e.getMostSpecificCause().getMessage()).contains("uq_property_code")) {
        // someone else took the code since the check
        throw codeTaken(property.toDetails().data().code(), e);
      }
      throw e;
    }
  }

  private static BusinessException codeTaken(String code, Throwable cause) {
    return new BusinessException(
        "Das Kürzel „" + code + "“ ist schon an eine andere Liegenschaft vergeben.", cause);
  }

  private static boolean maySeeIban() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(a -> IBAN_AUTHORITIES.contains(a.getAuthority()));
  }
}
