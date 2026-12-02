package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fuel deliveries, stock readings and FIFO valuation (F-33, R-08, E-08).
 *
 * <p>{@link SettlementLock} is implemented by the settlement module (#93). Until a bean exists, no
 * period counts as locked; the provider picks the implementation up as soon as it is there.
 */
@Service
@Transactional(readOnly = true)
class FuelServiceImpl implements FuelService {

  private static final MonthDay YEAR_END = MonthDay.of(12, 31);
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final FuelDeliveryRepository deliveries;
  private final FuelStockReadingRepository readings;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  FuelServiceImpl(
      FuelDeliveryRepository deliveries,
      FuelStockReadingRepository readings,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.deliveries = deliveries;
    this.readings = readings;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long recordDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount) {
    settlementLock().assertNotLocked(propertyId, deliveryDate);
    if (quantity == null || quantity.signum() <= 0) {
      throw new BusinessException("Die Liefermenge muss größer als 0 sein.");
    }
    if (amount == null || amount.isNegative()) {
      throw new BusinessException("Der Lieferbetrag darf nicht negativ sein.");
    }
    if (unit == null || unit.isBlank()) {
      throw new BusinessException("Bitte die Einheit der Liefermenge angeben.");
    }
    FuelDelivery delivery =
        deliveries.save(
            new FuelDelivery(
                propertyId, deliveryDate, supplier, quantity, unit, centsOnly(amount)));
    changes.changed(propertyId, deliveryDate.getYear());
    return delivery.getId();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long recordStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value) {
    settlementLock().assertNotLocked(propertyId, readingDate);
    if (quantity == null || quantity.signum() < 0) {
      throw new BusinessException("Der Bestand darf nicht negativ sein.");
    }
    if (capacity != null && quantity.compareTo(capacity) > 0) {
      throw new BusinessException("Der Bestand übersteigt die Lagerkapazität.");
    }
    if (value != null && value.isNegative()) {
      throw new BusinessException("Der Wert des Bestands darf nicht negativ sein.");
    }
    FuelStockReading reading =
        readings
            .findByPropertyIdAndReadingDate(propertyId, readingDate)
            .orElseGet(() -> new FuelStockReading(propertyId, readingDate, quantity));
    reading.setQuantity(quantity);
    reading.setCapacity(capacity);
    reading.setDeterminationMethod(determinationMethod);
    reading.setStockValue(value == null ? null : centsOnly(value));
    long id = readings.save(reading).getId();
    changes.changed(propertyId, readingDate.getYear());
    if (MonthDay.from(readingDate).equals(YEAR_END)) {
      // the closing stock of a year is the opening stock of the next one
      changes.changed(propertyId, readingDate.getYear() + 1);
    }
    return id;
  }

  @Override
  public Optional<FuelCosts> fuelCosts(long propertyId, int year) {
    LocalDate start = LocalDate.of(year, 1, 1);
    LocalDate end = YEAR_END.atYear(year);
    List<FuelDelivery> yearDeliveries =
        deliveries.findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
            propertyId, start, end);
    Optional<FuelStockReading> opening = openingReading(propertyId, year);
    Optional<FuelStockReading> closing = readings.findByPropertyIdAndReadingDate(propertyId, end);
    if (yearDeliveries.isEmpty() && opening.isEmpty() && closing.isEmpty()) {
      return Optional.empty();
    }
    if (closing.isEmpty()) {
      throw new BusinessException(
          "Für den 31.12." + year + " fehlt die Bestandsablesung (Stichtagsbestand).");
    }
    BigDecimal openingQuantity = opening.map(FuelStockReading::getQuantity).orElse(BigDecimal.ZERO);
    Money openingValue = opening.isPresent() ? opening.get().getStockValue() : Money.ZERO;
    if (openingValue == null && openingQuantity.signum() == 0) {
      openingValue = Money.ZERO; // an empty tank needs no value
    }
    if (openingValue == null) {
      throw new BusinessException(
          "Der Anfangsbestand zum 31.12."
              + (year - 1)
              + " ist nicht bewertet. Bitte zuerst das Vorjahr bewerten.");
    }
    try {
      return Optional.of(
          FifoValuation.value(
              propertyId,
              year,
              openingQuantity,
              openingValue,
              yearDeliveries.stream()
                  .map(d -> new FifoValuation.Delivery(d.getQuantity(), d.getAmount()))
                  .toList(),
              closing.get().getQuantity()));
    } catch (IllegalArgumentException e) {
      throw new BusinessException(
          "Der Endbestand ist größer als Anfangsbestand und Lieferungen zusammen"
              + " (negativer Verbrauch). Bitte die Ablesungen prüfen.",
          e);
    }
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public FuelCosts valuateYear(long propertyId, int year) {
    LocalDate end = YEAR_END.atYear(year);
    settlementLock().assertNotLocked(propertyId, end);
    FuelCosts costs =
        fuelCosts(propertyId, year)
            .orElseThrow(() ->
                new BusinessException("Für " + year + " sind keine Brennstoffdaten erfasst."));
    FuelStockReading closing =
        readings.findByPropertyIdAndReadingDate(propertyId, end).orElseThrow();
    closing.setStockValue(costs.closingValue().rounded());
    changes.changed(propertyId, year + 1);
    return costs;
  }

  /**
   * The opening stock of a year is the reading of 31.12. of the previous year. Without any earlier
   * reading the property starts with an empty stock; an earlier reading without the one of 31.12.
   * means a year is missing.
   */
  private Optional<FuelStockReading> openingReading(long propertyId, int year) {
    LocalDate previousEnd = YEAR_END.atYear(year - 1);
    Optional<FuelStockReading> latest =
        readings.findFirstByPropertyIdAndReadingDateLessThanEqualOrderByReadingDateDesc(
            propertyId, previousEnd);
    if (latest.isPresent() && !latest.get().getReadingDate().equals(previousEnd)) {
      throw new BusinessException(
          "Für den 31.12." + (year - 1) + " fehlt die Bestandsablesung (Anfangsbestand).");
    }
    return latest;
  }

  private SettlementLock settlementLock() {
    return lock.getIfAvailable(SettlementLock::none);
  }

  private static Money centsOnly(Money amount) {
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException("Beträge bitte auf Cent genau angeben.");
    }
    return amount;
  }
}
