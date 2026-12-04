package de.immomaster.settlement.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.settlement.PrecheckItem;
import de.immomaster.settlement.PrecheckResult;
import de.immomaster.settlement.PrecheckService;
import java.time.Clock;
import java.time.ZoneId;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Pre-check of settlement periods (F-41). See {@link PrecheckService} for the rules. */
@Service
@Transactional(readOnly = true)
class PrecheckServiceImpl implements PrecheckService {

  private static final String READ_ROLES = "hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')";
  private static final String WRITE_ROLES = "hasAnyRole('ADMIN', 'CLERK')";

  private final SettlementPeriodRepository periods;
  private final PropertyService properties;
  private final SettlementInputCollector collector;
  private final Clock clock;
  private final Precheck precheck = new Precheck();

  // There is no Clock bean in production; tests may provide a fixed one (same pattern as release).
  @Autowired
  PrecheckServiceImpl(
      SettlementPeriodRepository periods,
      PropertyService properties,
      SettlementInputCollector collector,
      ObjectProvider<Clock> clock) {
    this(
        periods,
        properties,
        collector,
        clock.getIfAvailable(() -> Clock.system(ZoneId.of("Europe/Berlin"))));
  }

  PrecheckServiceImpl(
      SettlementPeriodRepository periods,
      PropertyService properties,
      SettlementInputCollector collector,
      Clock clock) {
    this.periods = periods;
    this.properties = properties;
    this.collector = collector;
    this.clock = clock;
  }

  @Override
  @PreAuthorize(READ_ROLES)
  public PrecheckResult precheck(long periodId) {
    return run(period(periodId));
  }

  @Override
  @PreAuthorize(READ_ROLES)
  public PrecheckResult precheck(long propertyId, int year) {
    var period = periods.findByPropertyIdAndYear(propertyId, year);
    if (period.isPresent()) {
      return run(period.get());
    }
    if (properties.findById(propertyId).isEmpty()) {
      throw new BusinessException("Die Liegenschaft wurde nicht gefunden.");
    }
    return run(propertyId, year, DateRange.ofYear(year), Set.of());
  }

  @Override
  @Transactional
  @PreAuthorize(WRITE_ROLES)
  public void confirmWarnings(long periodId, Collection<String> warningKeys) {
    SettlementPeriod period = period(periodId);
    if (period.getStatus().isLocked()) {
      throw new BusinessException(
          "Die Abrechnungsperiode ist freigegeben. Warnungen können nicht mehr bestätigt werden.");
    }
    Set<String> current =
        run(period).warnings().stream().map(PrecheckItem::key).collect(Collectors.toSet());
    Set<String> keys = new TreeSet<>(warningKeys);
    if (!current.containsAll(keys)) {
      throw new BusinessException(
          "Die Daten der Periode haben sich geändert. Bitte die Vorprüfung erneut ansehen und die"
              + " Warnungen dann bestätigen.");
    }
    period.confirmPrecheckWarnings(keys, clock.instant(), SettlementEntity.currentUser());
  }

  @Override
  @PreAuthorize(WRITE_ROLES)
  public PrecheckResult requireCalculable(long periodId) {
    return requireNoBlockers(run(period(periodId)));
  }

  /**
   * The pre-check of a period, evaluated on input that was already collected. The calculation run
   * uses it so it collects the input only once (NF-22).
   */
  static PrecheckResult evaluate(
      Precheck precheck, SettlementPeriod period, SettlementInputCollector.CollectedInput input) {
    return new PrecheckResult(
        period.getPropertyId(),
        period.getYear(),
        period.getPeriod(),
        precheck.check(input),
        period.getPrecheckConfirmedWarnings());
  }

  /**
   * Returns the result if the period can be calculated (F-41).
   *
   * @throws BusinessException with a German message if it has errors or unconfirmed warnings
   */
  static PrecheckResult requireNoBlockers(PrecheckResult result) {
    int errors = result.errors().size();
    if (errors > 0) {
      throw new BusinessException(
          errors == 1
              ? "Die Vorprüfung hat einen Fehler. Bitte erst die Daten korrigieren."
              : "Die Vorprüfung hat " + errors + " Fehler. Bitte erst die Daten korrigieren.");
    }
    List<PrecheckItem> open = result.unconfirmedWarnings();
    if (!open.isEmpty()) {
      throw new BusinessException(
          open.size() == 1
              ? "Eine Warnung der Vorprüfung ist noch nicht bestätigt."
              : open.size() + " Warnungen der Vorprüfung sind noch nicht bestätigt.");
    }
    return result;
  }

  private SettlementPeriod period(long periodId) {
    return periods
        .findById(periodId)
        .orElseThrow(() -> new BusinessException("Die Abrechnungsperiode wurde nicht gefunden."));
  }

  private PrecheckResult run(SettlementPeriod period) {
    return evaluate(
        precheck,
        period,
        collector.collect(period.getPropertyId(), period.getYear(), period.getPeriod()));
  }

  private PrecheckResult run(long propertyId, int year, DateRange range, Set<String> confirmed) {
    List<PrecheckItem> items = precheck.check(collector.collect(propertyId, year, range));
    return new PrecheckResult(propertyId, year, range, items, confirmed);
  }
}
