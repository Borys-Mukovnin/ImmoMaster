package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.Money;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.Co2CostDetails;
import de.immomaster.costs.Co2CostService;
import de.immomaster.masterdata.PropertyService;
import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Recording of the CO2 costs (F-35). See {@link Co2CostService}. */
@Service
@Transactional(readOnly = true)
class Co2CostServiceImpl implements Co2CostService {

  private static final int EMISSIONS_SCALE = 3;

  private final Co2CostRepository co2Costs;
  private final PropertyService properties;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;

  Co2CostServiceImpl(
      Co2CostRepository co2Costs,
      PropertyService properties,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock) {
    this.co2Costs = co2Costs;
    this.properties = properties;
    this.changes = changes;
    this.lock = lock;
  }

  @Override
  public Optional<Co2CostDetails> find(long propertyId, int year) {
    return co2Costs
        .findByPropertyIdAndYear(propertyId, year)
        .map(c ->
            new Co2CostDetails(
                c.getId(),
                c.getPropertyId(),
                c.getYear(),
                c.getAmount(),
                c.getEmissionsKg(),
                c.getVersion()));
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public long record(
      long propertyId, int year, Money amount, BigDecimal emissionsKg, Long expectedVersion) {
    if (properties.findById(propertyId).isEmpty()) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
    lock.getIfAvailable(SettlementLock::none).assertNotLocked(propertyId, DateRange.ofYear(year));
    if (amount == null || amount.isNegative()) {
      throw new BusinessException("Die CO2-Kosten dürfen nicht negativ sein.");
    }
    if (amount.amount().stripTrailingZeros().scale() > Money.SCALE) {
      throw new BusinessException("Beträge bitte auf Cent genau angeben.");
    }
    if (emissionsKg == null || emissionsKg.signum() < 0) {
      throw new BusinessException("Der CO2-Ausstoß darf nicht negativ sein.");
    }
    if (emissionsKg.stripTrailingZeros().scale() > EMISSIONS_SCALE) {
      throw new BusinessException(
          "Den CO2-Ausstoß bitte mit höchstens 3 Nachkommastellen angeben.");
    }

    Optional<Co2Cost> existing = co2Costs.findByPropertyIdAndYear(propertyId, year);
    Co2Cost co2Cost;
    if (existing.isPresent()) {
      co2Cost = existing.get();
      if (expectedVersion == null) {
        throw new BusinessException(
            "Für dieses Jahr sind bereits CO2-Kosten erfasst. Bitte die Seite neu laden.");
      }
      if (co2Cost.getVersion() != expectedVersion) {
        throw new OptimisticLockingFailureException(
            "CO2 costs of property " + propertyId + " in " + year + " were changed meanwhile");
      }
      co2Cost.change(amount, emissionsKg);
    } else {
      co2Cost = co2Costs.save(new Co2Cost(propertyId, year, amount, emissionsKg));
    }
    changes.changed(propertyId, year);
    return co2Cost.getId();
  }
}
