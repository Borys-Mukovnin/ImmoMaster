package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.settlement.SettlementPeriodSummary;
import de.immomaster.settlement.SettlementService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Settlement periods (F-40). See {@link SettlementService} for the rules. */
@Service
@Transactional(readOnly = true)
class SettlementServiceImpl implements SettlementService {

  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";
  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  private final SettlementPeriodRepository periods;
  private final PropertyService properties;
  private final CalculationLock lock;

  SettlementServiceImpl(
      SettlementPeriodRepository periods, PropertyService properties, CalculationLock lock) {
    this.periods = periods;
    this.properties = properties;
    this.lock = lock;
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public long createPeriod(long propertyId, int year) {
    if (year < MIN_YEAR || year > MAX_YEAR) {
      throw new BusinessException(
          "Das Abrechnungsjahr muss zwischen " + MIN_YEAR + " und " + MAX_YEAR + " liegen.");
    }
    if (properties.findById(propertyId).isEmpty()) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
    if (periods.findByPropertyIdAndYear(propertyId, year).isPresent()) {
      throw duplicate(year);
    }
    try {
      return periods
          .saveAndFlush(new SettlementPeriod(propertyId, year, DateRange.ofYear(year)))
          .getId();
    } catch (DataIntegrityViolationException e) {
      // created concurrently (unique constraint on property and year)
      throw duplicate(year);
    }
  }

  @Override
  public Optional<SettlementPeriodSummary> findPeriod(long periodId) {
    return periods.findById(periodId).map(SettlementServiceImpl::toSummary);
  }

  @Override
  public Optional<SettlementPeriodSummary> findPeriod(long propertyId, int year) {
    return periods.findByPropertyIdAndYear(propertyId, year).map(SettlementServiceImpl::toSummary);
  }

  @Override
  public List<SettlementPeriodSummary> periodsOf(long propertyId) {
    return periods.findByPropertyIdOrderByYearDesc(propertyId).stream()
        .map(SettlementServiceImpl::toSummary)
        .toList();
  }

  @Override
  public Optional<LocalDate> lastReleaseDate(long propertyId, DateRange leasePeriod) {
    return overlapping(propertyId, leasePeriod).stream()
        .filter(p -> p.getStatus().isLocked())
        .map(SettlementPeriod::getReleasedAt)
        .filter(Objects::nonNull)
        .max(Comparator.naturalOrder())
        .map(at -> LocalDate.ofInstant(at, BERLIN));
  }

  @Override
  public boolean hasOpenPeriod(long propertyId, DateRange leasePeriod) {
    Objects.requireNonNull(leasePeriod, "leasePeriod");
    if (leasePeriod.isOpen()) {
      return true;
    }
    List<SettlementPeriod> overlapping = overlapping(propertyId, leasePeriod);
    boolean unfinished = overlapping.stream().anyMatch(p -> !p.getStatus().isLocked());
    // Leases whose last year has no period (e.g. settled in Excel before go-live) stay open here in
    // R1: docs/decisions/2026-12-07-admin-excel-settled-tenants-stay-in-r1.md
    boolean lastDaySettled =
        overlapping.stream().anyMatch(p -> p.getPeriod().contains(leasePeriod.end()));
    return unfinished || !lastDaySettled;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void holdCalculations() {
    lock.forInputChange();
  }

  // a property has one period per year, so loading all of them is cheap
  private List<SettlementPeriod> overlapping(long propertyId, DateRange leasePeriod) {
    Objects.requireNonNull(leasePeriod, "leasePeriod");
    return periods.findByPropertyIdOrderByYearDesc(propertyId).stream()
        .filter(p -> p.getPeriod().overlaps(leasePeriod))
        .toList();
  }

  private static BusinessException duplicate(int year) {
    return new BusinessException(
        "Für diese Liegenschaft gibt es schon eine Abrechnungsperiode " + year + ".");
  }

  static SettlementPeriodSummary toSummary(SettlementPeriod period) {
    return new SettlementPeriodSummary(
        period.getId(),
        period.getPropertyId(),
        period.getYear(),
        period.getPeriod(),
        period.getStatus(),
        period.getReleaseNumber(),
        period.getReleasedAt(),
        period.getReleasedBy(),
        period.isControlTotalsPassed(),
        period.getVersion());
  }
}
