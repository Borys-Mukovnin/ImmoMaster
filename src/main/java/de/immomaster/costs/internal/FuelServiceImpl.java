package de.immomaster.costs.internal;

import de.immomaster.common.Money;
import de.immomaster.costs.FuelCosts;
import de.immomaster.costs.FuelService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * {@link FuelService} on top of {@link FuelEntryServiceImpl}, which has the rules, transactions and
 * role checks (F-33, R-08).
 */
@Service
class FuelServiceImpl implements FuelService {

  private final FuelEntryServiceImpl entries;

  FuelServiceImpl(FuelEntryServiceImpl entries) {
    this.entries = entries;
  }

  @Override
  public long recordDelivery(
      long propertyId,
      LocalDate deliveryDate,
      String supplier,
      BigDecimal quantity,
      String unit,
      Money amount) {
    return entries.recordDelivery(propertyId, deliveryDate, supplier, quantity, unit, amount);
  }

  @Override
  public long recordStockReading(
      long propertyId,
      LocalDate readingDate,
      BigDecimal quantity,
      BigDecimal capacity,
      String determinationMethod,
      Money value) {
    return entries.recordStockReading(
        propertyId, readingDate, quantity, capacity, determinationMethod, value);
  }

  @Override
  public Optional<FuelCosts> fuelCosts(long propertyId, int year) {
    return entries.fuelCosts(propertyId, year);
  }
}
