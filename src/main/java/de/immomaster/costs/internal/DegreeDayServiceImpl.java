package de.immomaster.costs.internal;

import de.immomaster.common.DateRange;
import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.costs.DegreeDayService;
import de.immomaster.costs.DegreeDayTable;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Degree-day table maintenance (F-37, BR-07). The 12 rows of a validity year are always updated
 * together. Optimistic locking (F-85) compares the version the user started from with the current
 * one, so a later save by someone else is rejected instead of being overwritten.
 *
 * <p>{@link SettlementLock} comes from the settlement module. TODO(#93): inject it directly once
 * the bean exists, so a missing bean fails at startup.
 */
@Service
@Transactional(readOnly = true)
class DegreeDayServiceImpl implements DegreeDayService {

  private static final int MIN_YEAR = 2000;
  private static final int MAX_YEAR = 2100;

  /** The business time zone, so the current year switches at midnight in Germany. */
  private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

  private final DegreeDayFactorRepository factors;
  private final PropertyService properties;
  private final CostDataChangedPublisher changes;
  private final ObjectProvider<SettlementLock> lock;
  private final ObjectProvider<Clock> clock;

  DegreeDayServiceImpl(
      DegreeDayFactorRepository factors,
      PropertyService properties,
      CostDataChangedPublisher changes,
      ObjectProvider<SettlementLock> lock,
      ObjectProvider<Clock> clock) {
    this.factors = factors;
    this.properties = properties;
    this.changes = changes;
    this.lock = lock;
    this.clock = clock;
  }

  @Override
  public List<Integer> validFromYears() {
    return factors.findValidFromYears();
  }

  @Override
  public Optional<DegreeDayTable> table(int validFromYear) {
    List<DegreeDayFactor> rows = factors.findByValidFromYearOrderByMonthAsc(validFromYear);
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new DegreeDayTable(
            validFromYear, rows.stream().map(DegreeDayFactor::getPerMille).toList()));
  }

  @Override
  public Optional<DegreeDayTable> tableFor(int year) {
    return factors.findValidFromYearFor(year).flatMap(this::table);
  }

  @Override
  public Optional<Long> tableVersion(int validFromYear) {
    return factors.findByValidFromYearOrderByMonthAsc(validFromYear).stream()
        .map(DegreeDayFactor::getVersion)
        .max(Long::compare);
  }

  @Override
  @Transactional
  @PreAuthorize("hasAnyRole('ADMIN', 'CLERK')")
  public void saveTable(int validFromYear, List<BigDecimal> perMille, Long expectedVersion) {
    if (validFromYear < MIN_YEAR || validFromYear > MAX_YEAR) {
      throw new BusinessException(
          "Das Gültigkeitsjahr muss zwischen " + MIN_YEAR + " und " + MAX_YEAR + " liegen.");
    }
    DegreeDayTable table = validated(validFromYear, perMille);
    DateRange affected = affectedYears(validFromYear);
    List<PropertySummary> allProperties = properties.findAll();
    SettlementLock settlementLock = lock.getIfAvailable(SettlementLock::none);
    for (PropertySummary property : allProperties) {
      settlementLock.assertNotLocked(property.id(), affected);
    }

    List<DegreeDayFactor> rows = factors.findByValidFromYearOrderByMonthAsc(validFromYear);
    // F-85: the user edited what they saw; if someone saved this year since, reject. A new year
    // that meanwhile exists counts as a concurrent change too (instead of a unique-key error).
    Optional<Long> currentVersion =
        rows.stream().map(DegreeDayFactor::getVersion).max(Long::compare);
    if (!currentVersion.equals(Optional.ofNullable(expectedVersion))) {
      throw new OptimisticLockingFailureException(
          "degree-day table " + validFromYear + " was changed in the meantime");
    }
    Map<Integer, DegreeDayFactor> existing =
        rows.stream().collect(Collectors.toMap(DegreeDayFactor::getMonth, Function.identity()));
    for (int month = 1; month <= 12; month++) {
      BigDecimal value = table.forMonth(month);
      DegreeDayFactor row = existing.get(month);
      if (row == null) {
        factors.save(new DegreeDayFactor(validFromYear, month, value));
      } else {
        row.setPerMille(value);
      }
    }
    publishChanges(allProperties, affected);
  }

  /** Checks the values and translates violations of BR-07 into German messages for the form. */
  private static DegreeDayTable validated(int validFromYear, List<BigDecimal> perMille) {
    if (perMille == null || perMille.size() != 12 || perMille.stream().anyMatch(v -> v == null)) {
      throw new BusinessException("Bitte für alle 12 Monate einen Promillewert angeben.");
    }
    for (BigDecimal value : perMille) {
      if (value.signum() < 0 || value.compareTo(DegreeDayTable.TOTAL) > 0) {
        throw new BusinessException("Jeder Monatswert muss zwischen 0 und 1.000 liegen.");
      }
      if (value.stripTrailingZeros().scale() > 3) {
        throw new BusinessException("Monatswerte bitte mit höchstens 3 Nachkommastellen angeben.");
      }
    }
    BigDecimal sum = perMille.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    if (sum.compareTo(DegreeDayTable.TOTAL) != 0) {
      throw new BusinessException(
          "Die 12 Monatswerte müssen zusammen genau 1.000 ergeben (aktuell: "
              + sum.stripTrailingZeros().toPlainString()
              + ").");
    }
    return new DegreeDayTable(validFromYear, perMille);
  }

  /**
   * The days a table of this validity year applies to: from 1 January of that year until the day
   * before the next newer table, or open-ended.
   */
  private DateRange affectedYears(int validFromYear) {
    LocalDate start = LocalDate.of(validFromYear, 1, 1);
    return factors.findValidFromYears().stream()
        .filter(year -> year > validFromYear)
        .findFirst()
        .map(next -> DateRange.of(start, LocalDate.of(next - 1, 12, 31)))
        .orElse(DateRange.from(start));
  }

  /**
   * Notifies settlement for every property and every affected year. An open-ended table is reported
   * up to the current year (later years have no settlement yet).
   */
  private void publishChanges(List<PropertySummary> allProperties, DateRange affected) {
    int first = affected.start().getYear();
    int last =
        affected.isOpen()
            ? Math.max(first, Year.now(clock.getIfAvailable(() -> Clock.system(BERLIN))).getValue())
            : affected.end().getYear();
    for (PropertySummary property : allProperties) {
      for (int year = first; year <= last; year++) {
        changes.changed(property.id(), year);
      }
    }
  }
}
