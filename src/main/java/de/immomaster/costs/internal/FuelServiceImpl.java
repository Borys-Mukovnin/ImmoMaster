package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.FuelStockReadingDetails;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fuel deliveries, stock readings and FIFO valuation (F-33, R-08, E-08). See {@link FuelService}
 * for the conventions. Opening values are never stored for later years; they are chained from the
 * first, manually valued reading, so changes in an earlier year cannot leave a stale value behind.
 *
 * <p>{@link SettlementLock} is implemented by the settlement module. TODO(#93): once that bean
 * exists, inject {@code SettlementLock} directly so a missing bean fails at startup instead of
 * silently not locking.
 */
@Service
// Reads: the settlement shows a failed fuel calculation in its pre-check (F-41), so the exception
// must not mark the caller's transaction rollback-only. Writes declare their own @Transactional.
@Transactional(readOnly = true, noRollbackFor = BusinessException.class)
class FuelServiceImpl implements FuelService {

  private static final MonthDay YEAR_END = MonthDay.of(12, 31);
  private static final int QUANTITY_SCALE = 3;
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
    validateDelivery(propertyId, deliveryDate, quantity, unit, amount);
    FuelDelivery delivery =
        deliveries.save(
            new FuelDelivery(
                propertyId, deliveryDate, supplier, quantity, unit, centsOnly(amount)));
    publishFrom(propertyId, deliveryDate.getYear());
    return delivery.getId();
  }

  @Override
  public List<FuelDeliveryDetails> deliveries(long propertyId, int year) {
    return deliveriesOf(propertyId, year).stream()
        .map(d ->
            new FuelDeliveryDetails(
                d.getId(),
                d.getPropertyId(),
                d.getDeliveryDate(),
                d.getSupplier(),
                d.getQuantity(),
                d.getUnit(),
                d.getAmount(),
                d.getVersion()))
        .toList();
  }

  @Override
  public List<FuelStockReadingDetails> stockReadings(long propertyId, int year) {
    LocalDate from = YEAR_END.atYear(year - 1);
    LocalDate to = YEAR_END.atYear(year);
    return readings.findByPropertyIdOrderByReadingDateAsc(propertyId).stream()
        .filter(r -> !r.getReadingDate().isBefore(from) && !r.getReadingDate().isAfter(to))
        .map(r ->
            new FuelStockReadingDetails(
                r.getId(),
                r.getPropertyId(),
                r.getReadingDate(),
                r.getQuantity(),
                r.getCapacity(),
                r.getDeterminationMethod(),
                r.getStockValue()))
        .toList();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void updateDelivery(
      long propertyId,
      long id,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount,
      long expectedVersion) {
    FuelDelivery delivery = loadDelivery(propertyId, id, expectedVersion);
    LocalDate oldDate = delivery.getDeliveryDate();
    assertFromDateNotLocked(delivery.getPropertyId(), oldDate);
    validateDelivery(delivery.getPropertyId(), deliveryDate, quantity, unit, amount);
    delivery.change(deliveryDate, supplier, quantity, unit, centsOnly(amount));
    publishFrom(delivery.getPropertyId(), Math.min(oldDate.getYear(), deliveryDate.getYear()));
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void deleteDelivery(long propertyId, long id, long expectedVersion) {
    FuelDelivery delivery = loadDelivery(propertyId, id, expectedVersion);
    assertFromDateNotLocked(delivery.getPropertyId(), delivery.getDeliveryDate());
    deliveries.delete(delivery);
    publishFrom(delivery.getPropertyId(), delivery.getDeliveryDate().getYear());
  }

  private FuelDelivery loadDelivery(long propertyId, long id, long expectedVersion) {
    FuelDelivery delivery =
        deliveries
            .findById(id)
            .filter(d -> d.getPropertyId() == propertyId)
            .orElseThrow(() -> new BusinessException("Die Lieferung wurde nicht gefunden."));
    if (delivery.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("fuel delivery " + id + " was changed meanwhile");
    }
    return delivery;
  }

  private void validateDelivery(
      long propertyId, LocalDate deliveryDate, BigDecimal quantity, String unit, Money amount) {
    if (deliveryDate == null) {
      throw new BusinessException("Bitte das Lieferdatum angeben.");
    }
    assertFromDateNotLocked(propertyId, deliveryDate);
    if (quantity == null || quantity.signum() <= 0) {
      throw new BusinessException("Die Liefermenge muss größer als 0 sein.");
    }
    requireQuantityScale(quantity);
    if (amount == null || amount.isNegative()) {
      throw new BusinessException("Der Lieferbetrag darf nicht negativ sein.");
    }
    if (unit == null || unit.isBlank()) {
      throw new BusinessException("Bitte die Einheit der Liefermenge angeben.");
    }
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
    if (readingDate == null) {
      throw new BusinessException("Bitte den Stichtag der Ablesung angeben.");
    }
    assertFromDateNotLocked(propertyId, readingDate);
    if (quantity == null || quantity.signum() < 0) {
      throw new BusinessException("Der Bestand darf nicht negativ sein.");
    }
    requireQuantityScale(quantity);
    if (capacity != null && capacity.signum() <= 0) {
      throw new BusinessException("Die Lagerkapazität muss größer als 0 sein.");
    }
    Optional<FuelStockReading> existing =
        readings.findByPropertyIdAndReadingDate(propertyId, readingDate);
    BigDecimal effectiveCapacity =
        capacity != null ? capacity : existing.map(FuelStockReading::getCapacity).orElse(null);
    if (effectiveCapacity != null && quantity.compareTo(effectiveCapacity) > 0) {
      throw new BusinessException("Der Bestand übersteigt die Lagerkapazität.");
    }
    if (value != null) {
      requireFirstOpeningStock(propertyId, readingDate);
      if (value.isNegative()) {
        throw new BusinessException("Der Wert des Bestands darf nicht negativ sein.");
      }
    }
    boolean yearEnd = MonthDay.from(readingDate).equals(YEAR_END);
    if (yearEnd) {
      requireNonNegativeConsumption(propertyId, readingDate.getYear(), quantity);
    }

    FuelStockReading reading =
        existing.orElseGet(() -> new FuelStockReading(propertyId, readingDate, quantity));
    reading.setQuantity(quantity);
    reading.setCapacity(effectiveCapacity);
    reading.setDeterminationMethod(determinationMethod);
    if (value != null) {
      reading.setStockValue(centsOnly(value));
    }
    long id = readings.save(reading).getId();
    // also every later year: a 31.12. reading is the opening stock of the next year
    publishFrom(propertyId, readingDate.getYear());
    return id;
  }

  @Override
  public Optional<FuelCosts> fuelCosts(long propertyId, int year) {
    LocalDate end = YEAR_END.atYear(year);
    List<FuelDelivery> yearDeliveries = deliveriesOf(propertyId, year);
    Optional<FuelStockReading> opening =
        readings.findByPropertyIdAndReadingDate(propertyId, end.minusYears(1));
    Optional<FuelStockReading> closing = readings.findByPropertyIdAndReadingDate(propertyId, end);
    if (yearDeliveries.isEmpty() && opening.isEmpty() && closing.isEmpty()) {
      return Optional.empty();
    }
    if (closing.isEmpty()) {
      throw new BusinessException(
          "Für den 31.12." + year + " fehlt die Bestandsablesung (Stichtagsbestand).");
    }
    BigDecimal openingQuantity = openingQuantity(propertyId, year);
    Money openingValue = openingValue(propertyId, year, openingQuantity);
    BigDecimal closingQuantity = closing.get().getQuantity();
    if (openingQuantity.add(sumQuantity(yearDeliveries)).compareTo(closingQuantity) < 0) {
      throw negativeConsumption();
    }
    return Optional.of(
        FifoValuation.value(
            propertyId,
            year,
            openingQuantity,
            openingValue,
            yearDeliveries.stream()
                .map(d -> new FifoValuation.Delivery(d.getQuantity(), d.getAmount()))
                .toList(),
            closingQuantity));
  }

  /**
   * Opening stock quantity of a year: the reading of 31.12. of the previous year. Without any
   * earlier reading the property starts with an empty tank; an earlier reading without the one of
   * 31.12. means a year is missing.
   */
  private BigDecimal openingQuantity(long propertyId, int year) {
    LocalDate previousEnd = YEAR_END.atYear(year - 1);
    Optional<FuelStockReading> latest =
        readings.findFirstByPropertyIdAndReadingDateLessThanEqualOrderByReadingDateDesc(
            propertyId, previousEnd);
    if (latest.isEmpty()) {
      return BigDecimal.ZERO;
    }
    if (!latest.get().getReadingDate().equals(previousEnd)) {
      throw new BusinessException(
          "Für den 31.12." + (year - 1) + " fehlt die Bestandsablesung (Anfangsbestand).");
    }
    return latest.get().getQuantity();
  }

  /**
   * Opening value of a year: the hand-entered value of the first reading, or the FIFO closing value
   * of the previous year (calculated, never stored).
   */
  private Money openingValue(long propertyId, int year, BigDecimal openingQuantity) {
    LocalDate previousEnd = YEAR_END.atYear(year - 1);
    Optional<FuelStockReading> opening =
        readings.findByPropertyIdAndReadingDate(propertyId, previousEnd);
    if (opening.isEmpty()) {
      return Money.ZERO; // empty tank at the start
    }
    if (isFirstReading(propertyId, previousEnd)) {
      Money value = opening.get().getStockValue();
      if (value == null && openingQuantity.signum() > 0) {
        throw new BusinessException(
            "Für den ersten Anfangsbestand zum 31.12."
                + (year - 1)
                + " bitte den Wert des Bestands erfassen.");
      }
      return value == null ? Money.ZERO : value;
    }
    return fuelCosts(propertyId, year - 1).orElseThrow().closingValue();
  }

  private boolean isFirstReading(long propertyId, LocalDate date) {
    return readings
        .findFirstByPropertyIdAndReadingDateLessThanEqualOrderByReadingDateDesc(
            propertyId, date.minusDays(1))
        .isEmpty();
  }

  private void requireFirstOpeningStock(long propertyId, LocalDate readingDate) {
    if (!MonthDay.from(readingDate).equals(YEAR_END) || !isFirstReading(propertyId, readingDate)) {
      throw new BusinessException(
          "Ein Wert kann nur für den ersten Anfangsbestand (erste Ablesung zum 31.12.) erfasst"
              + " werden. Spätere Werte ergeben sich aus der FIFO-Bewertung.");
    }
  }

  /**
   * Rejects a closing stock that is larger than opening stock plus deliveries (R-08). Only checked
   * when the opening stock (31.12. of the previous year) exists; the first reading of a property is
   * itself an opening stock, and readings may be entered out of order (fuelCosts reports gaps).
   */
  private void requireNonNegativeConsumption(long propertyId, int year, BigDecimal closing) {
    LocalDate previousEnd = YEAR_END.atYear(year - 1);
    Optional<FuelStockReading> opening =
        readings.findByPropertyIdAndReadingDate(propertyId, previousEnd);
    if (opening.isEmpty()) {
      return;
    }
    BigDecimal available =
        opening.get().getQuantity().add(sumQuantity(deliveriesOf(propertyId, year)));
    if (available.compareTo(closing) < 0) {
      throw negativeConsumption();
    }
  }

  private List<FuelDelivery> deliveriesOf(long propertyId, int year) {
    return deliveries.findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
        propertyId, LocalDate.of(year, 1, 1), YEAR_END.atYear(year));
  }

  private static BigDecimal sumQuantity(List<FuelDelivery> list) {
    return list.stream().map(FuelDelivery::getQuantity).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /**
   * A change with effect from this day also changes every later year (their opening stock), so no
   * day from here on may lie in a released settlement period (BR-08).
   */
  private void assertFromDateNotLocked(long propertyId, LocalDate date) {
    lock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, DateRange.from(date));
  }

  /** Publishes the change for the year and every later year that has fuel readings. */
  private void publishFrom(long propertyId, int fromYear) {
    int lastYear =
        readings.findByPropertyIdOrderByReadingDateAsc(propertyId).stream()
            .filter(r -> MonthDay.from(r.getReadingDate()).equals(YEAR_END))
            .mapToInt(r -> r.getReadingDate().getYear() + 1)
            .max()
            .orElse(fromYear);
    for (int year = fromYear; year <= Math.max(fromYear, lastYear); year++) {
      changes.changed(propertyId, year);
    }
  }

  private static BusinessException negativeConsumption() {
    return new BusinessException(
        "Der Endbestand ist größer als Anfangsbestand und Lieferungen zusammen"
            + " (negativer Verbrauch). Bitte die Ablesungen prüfen.");
  }

  private static void requireQuantityScale(BigDecimal quantity) {
    if (quantity.stripTrailingZeros().scale() > QUANTITY_SCALE) {
      throw new BusinessException("Mengen bitte mit höchstens 3 Nachkommastellen angeben.");
    }
  }

  private static Money centsOnly(Money amount) {
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException("Beträge bitte auf Cent genau angeben.");
    }
    return amount;
  }
}
