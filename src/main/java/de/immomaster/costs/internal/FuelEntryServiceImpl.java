package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelDeliveryDetails;
import de.immomaster.costs.FuelEntryService;
import de.immomaster.costs.FuelService;
import de.immomaster.costs.FuelStockReadingDetails;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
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
 * <p>{@link FuelServiceImpl} offers the methods of {@link FuelService} from here. It is a bean of
 * its own, so that a test can replace {@code FuelService} without removing this one.
 *
 * <p>{@link SettlementLock} is implemented by the settlement module. TODO(#93): once that bean
 * exists, inject {@code SettlementLock} directly so a missing bean fails at startup instead of
 * silently not locking.
 */
@Service
// Reads: the settlement shows a failed fuel calculation in its pre-check (F-41), so the exception
// must
// not mark the caller's transaction rollback-only. Writes declare their own @Transactional.
@Transactional(readOnly = true, noRollbackFor = BusinessException.class)
class FuelEntryServiceImpl implements FuelEntryService {

  private static final MonthDay YEAR_END = MonthDay.of(12, 31);
  private static final int QUANTITY_SCALE = 3;
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final String READ_ROLES = "hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')";

  /**
   * First key of the advisory lock: "new fuel delivery per property" (second key: the property).
   */
  private static final int LOCK_NAMESPACE = 33_001;

  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;

  /** The quantity columns are NUMERIC(14,3). */
  private static final BigDecimal QUANTITY_LIMIT = new BigDecimal("100000000000");

  /** The amount columns are NUMERIC(14,2). */
  private static final Money AMOUNT_LIMIT = Money.of("1000000000000");

  private final FuelDeliveryRepository deliveries;
  private final FuelStockReadingRepository readings;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  FuelEntryServiceImpl(
      FuelDeliveryRepository deliveries,
      FuelStockReadingRepository readings,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.deliveries = deliveries;
    this.readings = readings;
    this.changes = changes;
    this.lock = lock;
  }

  /** See {@link FuelService#recordDelivery}. */
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long recordDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount) {
    checkDelivery(deliveryDate, supplier, quantity, unit, amount);
    assertFromDateNotLocked(propertyId, deliveryDate);
    FuelDelivery delivery =
        deliveries.save(
            new FuelDelivery(
                propertyId, deliveryDate, blankToNull(supplier), quantity, unit.strip(), amount));
    publishFrom(propertyId, deliveryDate.getYear());
    return delivery.getId();
  }

  /** See {@link FuelService#recordStockReading}. */
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long recordStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value) {
    checkReading(readingDate, quantity, capacity, determinationMethod, value);
    assertFromDateNotLocked(propertyId, readingDate);
    Optional<FuelStockReading> existing =
        readings.findByPropertyIdAndReadingDate(propertyId, readingDate);
    BigDecimal effectiveCapacity =
        capacity != null ? capacity : existing.map(FuelStockReading::getCapacity).orElse(null);
    checkStock(propertyId, readingDate, quantity, effectiveCapacity, value);
    FuelStockReading reading =
        existing.orElseGet(() -> new FuelStockReading(propertyId, readingDate, quantity));
    reading.setQuantity(quantity);
    reading.setCapacity(effectiveCapacity);
    reading.setDeterminationMethod(blankToNull(determinationMethod));
    if (value != null) {
      reading.setStockValue(value);
    }
    long id = readings.save(reading).getId();
    // also every later year: a 31.12. reading is the opening stock of the next year
    publishFrom(propertyId, readingDate.getYear());
    return id;
  }

  /** See {@link FuelService#fuelCosts}. */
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
    requireOneUnit(propertyId, year, yearDeliveries, openingQuantity);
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

  @Override
  @PreAuthorize(READ_ROLES)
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
  @PreAuthorize(READ_ROLES)
  public Optional<String> unit(long propertyId, int year) {
    SortedSet<String> units = unitsOf(deliveriesOf(propertyId, year));
    if (units.isEmpty()) {
      return latestDeliveryBefore(propertyId, year)
          .or(() ->
              deliveries.findFirstByPropertyIdAndDeliveryDateAfterOrderByDeliveryDateAscIdAsc(
                  propertyId, YEAR_END.atYear(year)))
          .map(FuelDelivery::getUnit);
    }
    return units.size() == 1 ? Optional.of(units.first()) : Optional.empty();
  }

  @Override
  @PreAuthorize(READ_ROLES)
  public List<FuelStockReadingDetails> stockReadings(long propertyId, int year) {
    List<FuelStockReading> all = readings.findByPropertyIdOrderByReadingDateAsc(propertyId);
    return all.stream()
        .filter(r -> !r.getReadingDate().isBefore(YEAR_END.atYear(year - 1)))
        .filter(r -> !r.getReadingDate().isAfter(YEAR_END.atYear(year)))
        .map(r ->
            new FuelStockReadingDetails(
                r.getId(),
                r.getPropertyId(),
                r.getReadingDate(),
                r.getQuantity(),
                r.getCapacity(),
                r.getDeterminationMethod(),
                r.getStockValue(),
                r == all.getFirst() && MonthDay.from(r.getReadingDate()).equals(YEAR_END),
                r.getVersion()))
        .toList();
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long addDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount) {
    checkDelivery(deliveryDate, supplier, quantity, unit, amount);
    // The second request of a double click waits here until the first one is committed. Two
    // properties that share a key only wait for each other, which is harmless.
    deliveries.lock(LOCK_NAMESPACE, Long.hashCode(propertyId));
    boolean recorded =
        deliveries
            .findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
                propertyId, deliveryDate, deliveryDate)
            .stream()
            .anyMatch(d ->
                Objects.equals(d.getSupplier(), blankToNull(supplier))
                    && d.getQuantity().compareTo(quantity) == 0
                    && d.getUnit().equalsIgnoreCase(unit.strip())
                    && d.getAmount().amount().compareTo(amount.amount()) == 0);
    if (recorded) {
      throw new BusinessException(
          "Diese Lieferung ist schon erfasst (gleiches Datum, gleicher Lieferant, gleiche Menge und"
              + " gleicher Betrag). Zwei gleiche Lieferungen bitte zu einer zusammenfassen.");
    }
    return recordDelivery(propertyId, deliveryDate, supplier, quantity, unit, amount);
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
    checkDelivery(deliveryDate, supplier, quantity, unit, amount);
    LocalDate formerDate = delivery.getDeliveryDate();
    boolean later = deliveryDate.isAfter(formerDate);
    LocalDate first = later ? formerDate : deliveryDate;
    LocalDate last = later ? deliveryDate : formerDate;
    assertFromDateNotLocked(propertyId, first);
    delivery.change(deliveryDate, blankToNull(supplier), quantity, unit.strip(), amount);
    deliveries.saveAndFlush(delivery);
    publishFrom(propertyId, first.getYear(), last.getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void deleteDelivery(long propertyId, long id, long expectedVersion) {
    FuelDelivery delivery = loadDelivery(propertyId, id, expectedVersion);
    assertFromDateNotLocked(propertyId, delivery.getDeliveryDate());
    deliveries.delete(delivery);
    deliveries.flush();
    publishFrom(propertyId, delivery.getDeliveryDate().getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long addStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value) {
    if (readingDate != null
        && readings.findByPropertyIdAndReadingDate(propertyId, readingDate).isPresent()) {
      throw new BusinessException(
          "Für diesen Stichtag gibt es schon eine Ablesung. Bitte bearbeiten Sie die vorhandene.");
    }
    return recordStockReading(
        propertyId, readingDate, quantity, capacity, determinationMethod, value);
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void updateStockReading(
      long propertyId,
      long id,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value,
      long expectedVersion) {
    FuelStockReading reading = loadReading(propertyId, id, expectedVersion);
    LocalDate date = reading.getReadingDate();
    checkReading(date, quantity, capacity, determinationMethod, value);
    assertFromDateNotLocked(propertyId, date);
    checkStock(propertyId, date, quantity, capacity, value);
    reading.setQuantity(quantity);
    reading.setCapacity(capacity);
    reading.setDeterminationMethod(blankToNull(determinationMethod));
    reading.setStockValue(value);
    readings.saveAndFlush(reading);
    publishFrom(propertyId, date.getYear());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void deleteStockReading(long propertyId, long id, long expectedVersion) {
    FuelStockReading reading = loadReading(propertyId, id, expectedVersion);
    assertFromDateNotLocked(propertyId, reading.getReadingDate());
    readings.delete(reading);
    readings.flush();
    int year = reading.getReadingDate().getYear();
    publishFrom(propertyId, year, year + 1);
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

  private FuelStockReading loadReading(long propertyId, long id, long expectedVersion) {
    FuelStockReading reading =
        readings
            .findById(id)
            .filter(r -> r.getPropertyId() == propertyId)
            .orElseThrow(() -> new BusinessException("Die Ablesung wurde nicht gefunden."));
    if (reading.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("stock reading " + id + " was changed meanwhile");
    }
    return reading;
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
    List<FuelDelivery> yearDeliveries = deliveriesOf(propertyId, year);
    requireOneUnit(propertyId, year, yearDeliveries, opening.get().getQuantity());
    BigDecimal available = opening.get().getQuantity().add(sumQuantity(yearDeliveries));
    if (available.compareTo(closing) < 0) {
      throw negativeConsumption();
    }
  }

  private List<FuelDelivery> deliveriesOf(long propertyId, int year) {
    return deliveries.findByPropertyIdAndDeliveryDateBetweenOrderByDeliveryDateAscIdAsc(
        propertyId, LocalDate.of(year, 1, 1), YEAR_END.atYear(year));
  }

  private Optional<FuelDelivery> latestDeliveryBefore(long propertyId, int year) {
    return deliveries.findFirstByPropertyIdAndDeliveryDateBeforeOrderByDeliveryDateDescIdDesc(
        propertyId, LocalDate.of(year, 1, 1));
  }

  /** The different units of the deliveries; "kg" and "KG" are the same. */
  private static SortedSet<String> unitsOf(List<FuelDelivery> list) {
    SortedSet<String> units = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    list.forEach(d -> units.add(d.getUnit()));
    return units;
  }

  /**
   * Quantities in different units can't be added up. The opening stock has the unit of the latest
   * delivery before the year; an empty one allows a change of the fuel.
   */
  private void requireOneUnit(
      long propertyId, int year, List<FuelDelivery> yearDeliveries, BigDecimal openingQuantity) {
    SortedSet<String> units = unitsOf(yearDeliveries);
    if (openingQuantity.signum() > 0) {
      latestDeliveryBefore(propertyId, year).ifPresent(d -> units.add(d.getUnit()));
    }
    if (units.size() > 1) {
      throw new BusinessException(
          "Anfangsbestand und Lieferungen "
              + year
              + " haben verschiedene Einheiten ("
              + String.join(", ", units)
              + "). Bitte alle Mengen in derselben Einheit erfassen.");
    }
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

  private void publishFrom(long propertyId, int fromYear) {
    publishFrom(propertyId, fromYear, fromYear);
  }

  /**
   * Publishes the change for the years given and every later year that has fuel readings. {@code
   * toYear} matters if the last reading is gone or the change reaches beyond it.
   */
  private void publishFrom(long propertyId, int fromYear, int toYear) {
    int lastYear =
        readings.findByPropertyIdOrderByReadingDateAsc(propertyId).stream()
            .filter(r -> MonthDay.from(r.getReadingDate()).equals(YEAR_END))
            .mapToInt(r -> r.getReadingDate().getYear() + 1)
            .max()
            .orElse(fromYear);
    for (int year = fromYear; year <= Math.max(toYear, lastYear); year++) {
      changes.changed(propertyId, year);
    }
  }

  private static BusinessException negativeConsumption() {
    return new BusinessException(
        "Der Endbestand ist größer als Anfangsbestand und Lieferungen zusammen"
            + " (negativer Verbrauch). Bitte die Ablesungen prüfen.");
  }

  private static void checkDelivery(
      LocalDate date, String supplier, BigDecimal quantity, String unit, Money amount) {
    if (date == null) {
      throw new BusinessException("Bitte das Lieferdatum angeben.");
    }
    requireYear(date, "Das Lieferdatum");
    requireLength(supplier, 200, "Der Lieferant");
    if (quantity == null || quantity.signum() <= 0) {
      throw new BusinessException("Die Liefermenge muss größer als 0 sein.");
    }
    requireQuantity(quantity);
    if (unit == null || unit.isBlank()) {
      throw new BusinessException("Bitte die Einheit der Liefermenge angeben.");
    }
    requireLength(unit, 20, "Die Einheit");
    if (amount == null) {
      throw new BusinessException("Bitte den Lieferbetrag angeben.");
    }
    if (amount.isNegative()) {
      throw new BusinessException("Der Lieferbetrag darf nicht negativ sein.");
    }
    requireAmount(amount);
  }

  private static void checkReading(
      LocalDate date, BigDecimal quantity, BigDecimal capacity, String method, Money value) {
    if (date == null) {
      throw new BusinessException("Bitte den Stichtag der Ablesung angeben.");
    }
    requireYear(date, "Der Stichtag");
    if (quantity == null) {
      throw new BusinessException("Bitte den Bestand angeben.");
    }
    if (quantity.signum() < 0) {
      throw new BusinessException("Der Bestand darf nicht negativ sein.");
    }
    requireQuantity(quantity);
    if (capacity != null) {
      if (capacity.signum() <= 0) {
        throw new BusinessException("Die Lagerkapazität muss größer als 0 sein.");
      }
      requireQuantity(capacity);
    }
    requireLength(method, 30, "Die Art der Ermittlung");
    if (value != null) {
      if (value.isNegative()) {
        throw new BusinessException("Der Wert des Bestands darf nicht negativ sein.");
      }
      requireAmount(value);
    }
  }

  /** Checks a reading against the capacity and the other readings of the property. */
  private void checkStock(
      long propertyId, LocalDate date, BigDecimal quantity, BigDecimal capacity, Money value) {
    if (capacity != null && quantity.compareTo(capacity) > 0) {
      throw new BusinessException("Der Bestand übersteigt die Lagerkapazität.");
    }
    if (value != null) {
      requireFirstOpeningStock(propertyId, date);
    }
    if (MonthDay.from(date).equals(YEAR_END)) {
      requireNonNegativeConsumption(propertyId, date.getYear(), quantity);
    }
  }

  private static void requireYear(LocalDate date, String field) {
    if (date.getYear() < MIN_YEAR || date.getYear() > MAX_YEAR) {
      throw new BusinessException(
          field + " muss in den Jahren " + MIN_YEAR + " bis " + MAX_YEAR + " liegen.");
    }
  }

  private static void requireLength(String text, int max, String field) {
    if (text != null && text.strip().length() > max) {
      throw new BusinessException(field + " darf höchstens " + max + " Zeichen lang sein.");
    }
  }

  private static void requireQuantity(BigDecimal quantity) {
    if (quantity.stripTrailingZeros().scale() > QUANTITY_SCALE) {
      throw new BusinessException("Mengen bitte mit höchstens 3 Nachkommastellen angeben.");
    }
    if (quantity.compareTo(QUANTITY_LIMIT) >= 0) {
      throw new BusinessException("Die Menge ist zu groß.");
    }
  }

  private static void requireAmount(Money amount) {
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException("Beträge bitte auf Cent genau angeben.");
    }
    if (!amount.isLessThan(AMOUNT_LIMIT)) {
      throw new BusinessException("Der Betrag ist zu groß.");
    }
  }

  private static String blankToNull(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }
}
