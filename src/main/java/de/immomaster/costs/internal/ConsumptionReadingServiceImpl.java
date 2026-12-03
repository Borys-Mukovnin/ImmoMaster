package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.AllocationMethod;
import de.immomaster.costs.ConsumptionReadingData;
import de.immomaster.costs.ConsumptionReadingService;
import de.immomaster.costs.ConsumptionSlot;
import de.immomaster.lease.LeaseService;
import de.immomaster.lease.LeaseUnitDetails;
import de.immomaster.lease.OccupancyService;
import de.immomaster.lease.UsageSegment;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.RentalUnitService;
import de.immomaster.masterdata.RentalUnitSummary;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumption values (F-36). See {@link ConsumptionReadingService} for the rules.
 *
 * <p>{@link SettlementLock} comes from the settlement module. TODO(#93): inject it directly once
 * the bean exists, so a missing bean fails at startup.
 */
@Service
@Transactional(readOnly = true)
class ConsumptionReadingServiceImpl implements ConsumptionReadingService {

  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;

  /** NUMERIC(24,10): 10 decimal places, 14 digits before the decimal point. */
  private static final int MAX_SCALE = 10;

  private static final int MAX_INTEGER_DIGITS = 14;

  private final ConsumptionReadingRepository readings;
  private final AllocationKeyRepository allocationKeys;
  private final PropertyService properties;
  private final RentalUnitService rentalUnits;
  private final LeaseService leases;
  private final OccupancyService occupancy;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  ConsumptionReadingServiceImpl(
      ConsumptionReadingRepository readings,
      AllocationKeyRepository allocationKeys,
      PropertyService properties,
      RentalUnitService rentalUnits,
      LeaseService leases,
      OccupancyService occupancy,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.readings = readings;
    this.allocationKeys = allocationKeys;
    this.properties = properties;
    this.rentalUnits = rentalUnits;
    this.leases = leases;
    this.occupancy = occupancy;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
  public List<ConsumptionSlot> slots(long propertyId, int year, String allocationKeyCode) {
    AllocationKey key = consumptionKey(allocationKeyCode);
    Map<String, BigDecimal> values = new HashMap<>();
    for (ConsumptionReading reading : stored(propertyId, year, key)) {
      values.put(
          user(reading.getRentalUnitId(), reading.getLeaseUnitId()), reading.getReadingValue());
    }
    return users(propertyId, year).stream()
        .map(slot ->
            new ConsumptionSlot(
                slot.rentalUnitId(),
                slot.rentalUnitCode(),
                slot.leaseUnitId(),
                slot.leaseNumber(),
                slot.period(),
                values.get(user(slot.rentalUnitId(), slot.leaseUnitId()))))
        .toList();
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public void saveReadings(
      long propertyId, int year, String allocationKeyCode, List<ConsumptionReadingData> input) {
    List<ConsumptionReadingData> data = input == null ? List.of() : input;
    if (year < MIN_YEAR || year > MAX_YEAR) {
      throw new BusinessException(
          "Das Abrechnungsjahr muss zwischen " + MIN_YEAR + " und " + MAX_YEAR + " liegen.");
    }
    if (properties.findById(propertyId).isEmpty()) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
    AllocationKey key = consumptionKey(allocationKeyCode);
    Map<String, ConsumptionSlot> allowed = new LinkedHashMap<>();
    for (ConsumptionSlot slot : users(propertyId, year)) {
      allowed.put(user(slot.rentalUnitId(), slot.leaseUnitId()), slot);
    }
    Set<String> seen = new HashSet<>();
    for (ConsumptionReadingData reading : data) {
      String user = user(reading.rentalUnitId(), reading.leaseUnitId());
      if (!allowed.containsKey(user)) {
        throw new BusinessException(
            reading.leaseUnitId() == null
                ? "Die Einheit stand im Jahr "
                    + year
                    + " nicht leer; für ihren Leerstand kann kein"
                    + " Verbrauchswert erfasst werden."
                : "Die Vertragsposition gehört nicht zur Liegenschaft oder war im Jahr "
                    + year
                    + " nicht aktiv.");
      }
      if (!seen.add(user)) {
        throw new BusinessException(
            "Für " + describe(allowed.get(user)) + " ist der Verbrauchswert doppelt angegeben.");
      }
      checkValue(reading.value(), allowed.get(user));
    }
    lock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, DateRange.ofYear(year));

    Map<String, ConsumptionReading> existing = new HashMap<>();
    for (ConsumptionReading reading : stored(propertyId, year, key)) {
      existing.put(user(reading.getRentalUnitId(), reading.getLeaseUnitId()), reading);
    }
    boolean changed = false;
    for (ConsumptionReadingData reading : data) {
      ConsumptionReading stored = existing.get(user(reading.rentalUnitId(), reading.leaseUnitId()));
      if (reading.value() == null) {
        if (stored != null) {
          readings.delete(stored);
          changed = true;
        }
      } else if (stored == null) {
        readings.save(
            new ConsumptionReading(
                propertyId,
                year,
                key,
                reading.rentalUnitId(),
                reading.leaseUnitId(),
                reading.value()));
        changed = true;
      } else if (stored.getReadingValue().compareTo(reading.value()) != 0) {
        stored.setReadingValue(reading.value());
        changed = true;
      }
    }
    if (changed) {
      changes.changed(propertyId, year);
    }
  }

  private AllocationKey consumptionKey(String code) {
    AllocationKey key =
        allocationKeys
            .findByCode(code == null ? "" : code.strip())
            .orElseThrow(() -> new BusinessException("Der Umlageschlüssel wurde nicht gefunden."));
    if (key.getAllocationMethod() != AllocationMethod.WVZ) {
      throw new BusinessException(
          "Verbrauchswerte gibt es nur für Umlageschlüssel nach Verbrauch (WVZ).");
    }
    return key;
  }

  private List<ConsumptionReading> stored(long propertyId, int year, AllocationKey key) {
    return readings.findByPropertyIdAndYearOrderByRentalUnitIdAsc(propertyId, year).stream()
        .filter(r -> r.getAllocationKey().getId().equals(key.getId()))
        .toList();
  }

  /**
   * The users of the year without values: lease units in use, then the vacancy of each unit that
   * was (partly) vacant on at least one day (E-10), like the users the pre-check (F-41) expects.
   */
  private List<ConsumptionSlot> users(long propertyId, int year) {
    List<RentalUnitSummary> units = rentalUnits.findByProperty(propertyId);
    if (units.isEmpty()) {
      return List.of();
    }
    Map<Long, String> codes =
        units.stream().collect(Collectors.toMap(RentalUnitSummary::id, RentalUnitSummary::code));
    DateRange period = DateRange.ofYear(year);
    List<ConsumptionSlot> slots = new ArrayList<>();
    for (LeaseUnitDetails leaseUnit : leases.leaseUnitsOfProperty(propertyId, period)) {
      long rentalUnitId = leaseUnit.leaseUnit().rentalUnitId();
      leaseUnit
          .activeIn(period)
          .ifPresent(used ->
              slots.add(
                  new ConsumptionSlot(
                      rentalUnitId,
                      codes.getOrDefault(rentalUnitId, "?"),
                      leaseUnit.leaseUnit().leaseUnitId(),
                      leaseUnit.leaseNumber(),
                      used,
                      null)));
    }
    Map<Long, LocalDate[]> vacancy = new LinkedHashMap<>();
    for (UsageSegment segment : occupancy.usageSegments(codes.keySet(), period)) {
      if (segment.vacantShare().signum() > 0) {
        vacancy.merge(
            segment.rentalUnitId(),
            new LocalDate[] {segment.period().start(), segment.period().end()},
            (a, b) -> new LocalDate[] {a[0], b[1]});
      }
    }
    vacancy.forEach((rentalUnitId, days) ->
        slots.add(
            new ConsumptionSlot(
                rentalUnitId,
                codes.getOrDefault(rentalUnitId, "?"),
                null,
                null,
                DateRange.of(days[0], days[1]),
                null)));
    slots.sort(
        Comparator.comparing(ConsumptionSlot::rentalUnitCode, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(ConsumptionSlot::isVacancy)
            .thenComparing(s -> s.period().start()));
    return slots;
  }

  private static void checkValue(BigDecimal value, ConsumptionSlot slot) {
    if (value == null) {
      return;
    }
    if (value.signum() < 0) {
      throw new BusinessException(
          "Der Verbrauchswert für " + describe(slot) + " darf nicht negativ sein.");
    }
    BigDecimal plain = value.stripTrailingZeros();
    if (plain.scale() > MAX_SCALE || plain.precision() - plain.scale() > MAX_INTEGER_DIGITS) {
      throw new BusinessException(
          "Der Verbrauchswert für "
              + describe(slot)
              + " hat zu viele Stellen (höchstens 14 vor und 10 nach dem Komma).");
    }
  }

  private static String describe(ConsumptionSlot slot) {
    return slot.isVacancy()
        ? "den Leerstand der Einheit " + slot.rentalUnitCode()
        : "die Einheit " + slot.rentalUnitCode() + " (Vertrag " + slot.leaseNumber() + ")";
  }

  private static String user(long rentalUnitId, Long leaseUnitId) {
    // the rental unit is part of the key, so a lease unit given with another unit is rejected
    return leaseUnitId == null
        ? "vacancy:" + rentalUnitId
        : "leaseUnit:" + rentalUnitId + ":" + leaseUnitId;
  }
}
